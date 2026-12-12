package com.komoxyz.hub.geofence.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.enums.FenceEventType;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Collision;
import com.komoxyz.hub.geofence.config.GeofenceProperties;
import com.komoxyz.hub.geofence.domain.CollisionDetector;
import com.komoxyz.hub.geofence.domain.CollisionTracker;
import com.komoxyz.hub.geofence.domain.FenceIndex;
import com.komoxyz.hub.geofence.domain.FenceState;
import com.komoxyz.hub.geofence.domain.FenceStateMachine;
import com.komoxyz.hub.geofence.domain.FenceStateSnapshot;
import com.komoxyz.hub.geofence.domain.FenceStateStore;
import com.komoxyz.hub.geofence.domain.FenceToleranceResolver;
import com.komoxyz.hub.geofence.domain.FenceTransition;
import com.komoxyz.hub.geofence.domain.GeometryJudge;
import com.komoxyz.hub.geofence.domain.ResolvedTolerances;
import com.komoxyz.hub.geofence.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.geofence.repository.TrackableSnapshotRepository;
import com.komoxyz.hub.geofence.support.GeofenceEventPublisher;
import com.komoxyz.hub.geofence.support.LocationMessage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 围栏判定的编排。<b>无事务</b>：状态在 Redis，事件在 MQ，中间没有可回滚的资源。
 *
 * <p>顺序固定（任务卡强制）：<b>先 CAS 落状态，成功后再发事件</b>。
 * 反过来一旦在两步之间崩溃，重放会再发一次 ENTER —— 订阅方无法区分。
 *
 * <p>坐标系的处理（这里刻意<b>不做</b>任何变换，变换是 ingest 的职责）：
 * <ul>
 *   <li>local 围栏 → 用消息里的 {@code local} 坐标，且要求 {@code zone_id} 与围栏一致；
 *       消息没有 local 坐标（例如 GPS 终端）时，这些围栏<b>本轮不判</b>。</li>
 *   <li>{@code EPSG:4326} 围栏 → 用消息里的 {@code wgs84} 经纬度。</li>
 *   <li>其它 CRS（如 {@code EPSG:32632}）的围栏：没有现成坐标可比，跳过并记 debug。
 *       真要用这类围栏，应把它建成 local 围栏 + zone（带控制点）。</li>
 * </ul>
 */
@Service
public class GeofenceService {

    private static final int CAS_ATTEMPTS = 3;

    /** 围栏状态 TTL：2 × timeout；timeout=-1（永不超时）时退化成 1 小时。 */
    private static final long DEFAULT_STATE_TTL_SECONDS = 3600L;
    private static final long MIN_STATE_TTL_SECONDS = 60L;

    private static final Logger log = LoggerFactory.getLogger(GeofenceService.class);

    private final GeofenceProperties properties;
    private final FenceIndex index;
    private final ProviderSnapshotRepository providers;
    private final TrackableSnapshotRepository trackables;
    private final FenceStateStore states;
    private final CollisionTracker collisions;
    private final GeofenceEventPublisher publisher;
    private final ObjectMapper mapper;
    private final Clock clock;

    public GeofenceService(GeofenceProperties properties,
                           FenceIndex index,
                           ProviderSnapshotRepository providers,
                           TrackableSnapshotRepository trackables,
                           FenceStateStore states,
                           CollisionTracker collisions,
                           GeofenceEventPublisher publisher,
                           ObjectMapper mapper,
                           Clock clock) {
        this.properties = properties;
        this.index = index;
        this.providers = providers;
        this.trackables = trackables;
        this.states = states;
        this.collisions = collisions;
        this.publisher = publisher;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 一条归一化位置进门：围栏判定 + 碰撞判定。 */
    public void handle(LocationMessage message) {
        if (message == null || message.providerId() == null || message.providerId().isBlank()) {
            return;
        }
        Instant now = clock.instant();
        Optional<LocationProvider> provider = providers.findById(message.providerId());
        Optional<Trackable> trackable = trackables.findByProvider(message.providerId());

        evaluateFences(message, provider.orElse(null), trackable.orElse(null), now);
        evaluateCollisions(message, trackable.orElse(null), now);
    }

    /**
     * 定时扫描：确认窗口到期（entry/exit_delay、*_timeout）与静默超时。
     *
     * <p>为什么不能只靠"下一条位置"：设备关机/离开场区后不会再发位置，
     * 只靠位置触发就永远发不出 EXIT(TIMEOUT)，围栏里会永远显示一个已经离场的人。
     */
    public void sweepTimeouts() {
        Instant now = clock.instant();
        for (String providerId : states.providerIds()) {
            Map<UUID, FenceStateSnapshot> snapshots = states.getProvider(providerId);
            if (snapshots.isEmpty()) {
                continue;
            }
            Optional<LocationProvider> provider = providers.findById(providerId);
            Optional<Trackable> trackable = trackables.findByProvider(providerId);
            for (Map.Entry<UUID, FenceStateSnapshot> entry : snapshots.entrySet()) {
                Optional<Fence> fence = index.find(entry.getKey());
                if (fence.isEmpty()) {
                    // 围栏被删：状态随 TTL 自然过期，不在这里删键（避免和消费线程争同一把锁）
                    continue;
                }
                ResolvedTolerances tolerances = FenceToleranceResolver.resolve(
                        provider.orElse(null), trackable.orElse(null), fence.get());
                applyExpiry(providerId, fence.get(), tolerances, trackable.orElse(null), now);
            }
        }
    }

    private void evaluateFences(LocationMessage message, LocationProvider provider, Trackable trackable, Instant now) {
        if (index.isEmpty()) {
            return;
        }
        long timestampMillis = message.timestampGenerated() == null
                ? now.toEpochMilli()
                : message.timestampGenerated().toInstant().toEpochMilli();
        Double altitude = message.altitude();
        // 本 provider 已有状态的围栏必须参与判定，否则“走出 candidate-margin”这一步看不到距离：
        // 粗筛只返回附近的围栏，人走得稍微远一点就不在候选里，状态机会停在 INSIDE 直到静默超时，
        // EXIT 的 derived_from 永远是 TIMEOUT。
        Map<UUID, FenceStateSnapshot> tracked = states.getProvider(message.providerId());
        if (message.hasLocal()) {
            evaluateFrame(message, provider, trackable, now, timestampMillis, altitude,
                    FenceIndex.frameKeyOf(message.zoneId(), "local"), message.local(), tracked);
        }
        if (message.hasWgs84()) {
            evaluateFrame(message, provider, trackable, now, timestampMillis, altitude,
                    FenceIndex.frameKeyOf(null, "EPSG:4326"), message.wgs84(), tracked);
        }
    }

    private void evaluateFrame(LocationMessage message, LocationProvider provider, Trackable trackable,
                               Instant now, long timestampMillis, Double altitude,
                               String frameKey, double[] coordinates,
                               Map<UUID, FenceStateSnapshot> tracked) {
        if (frameKey == null || coordinates == null || coordinates.length < 2) {
            return;
        }
        List<Fence> candidates = index.candidates(frameKey, message.floor(), coordinates[0], coordinates[1],
                properties.candidateMarginMeters());
        Set<UUID> seen = new HashSet<>(candidates.size() * 2);
        candidates.forEach(fence -> seen.add(fence.id()));
        for (UUID fenceId : tracked.keySet()) {
            if (!seen.contains(fenceId)) {
                index.find(fenceId).ifPresent(fence -> {
                    candidates.add(fence);
                    seen.add(fenceId);
                });
            }
        }
        for (Fence fence : candidates) {
            // 双保险：索引按 frame 分桶，这里再确认一次，防止未来某个改动把桶混掉
            if (!frameKey.equals(FenceIndex.frameKeyOf(fence))) {
                continue;
            }
            ResolvedTolerances tolerances = FenceToleranceResolver.resolve(provider, trackable, fence);
            if (!GeometryJudge.verticallyApplicable(fence, message.floor(), altitude,
                    properties.floorHeightMeters())) {
                continue;
            }
            double signedDistance = GeometryJudge.signedDistanceMeters(fence, coordinates[0], coordinates[1]);
            applyLocation(message.providerId(), fence, tolerances, signedDistance, trackable, timestampMillis, now);
        }
    }

    /** 单条位置对单个围栏的"读-算-原子写-发事件"。 */
    private void applyLocation(String providerId, Fence fence, ResolvedTolerances tolerances,
                               double signedDistance, Trackable trackable, long timestampMillis, Instant now) {
        Duration ttl = stateTtl(tolerances);
        for (int attempt = 0; attempt < CAS_ATTEMPTS; attempt++) {
            Optional<FenceStateSnapshot> existing = states.get(providerId, fence.id());
            if (existing.isPresent() && existing.get().lastTsMillis() != null
                    && timestampMillis <= existing.get().lastTsMillis()) {
                // 幂等：重复投递 / 比已处理位置更旧的消息
                return;
            }
            Plan plan = plan(existing, signedDistance, tolerances, now, timestampMillis);
            if (states.compareAndSet(providerId, fence.id(), existing.orElse(null), plan.next(), ttl)) {
                plan.events().forEach(event -> publishFenceEvent(providerId, fence, trackable, event, now));
                return;
            }
        }
        log.warn("gave up updating fence state for provider {} fence {} after {} attempts",
                providerId, fence.id(), CAS_ATTEMPTS);
    }

    /** 纯计算：旧状态 + 新位置 → 新状态 + 期间应发的事件。 */
    private Plan plan(Optional<FenceStateSnapshot> existing, double signedDistance,
                      ResolvedTolerances tolerances, Instant now, long timestampMillis) {
        FenceStateSnapshot snapshot = existing.orElseGet(() -> FenceStateSnapshot.initial(now));
        var state = snapshot.state();
        Instant since = snapshot.since() == null ? now : snapshot.since();
        Instant pendingUntil = snapshot.pendingUntil();
        List<FenceTransition> events = new ArrayList<>();

        // 1) 定时器可能还没来得及跑：先结算到期的确认窗口
        Optional<FenceTransition> expired = FenceStateMachine.checkPending(state, pendingUntil, now);
        if (expired.isPresent()) {
            events.add(expired.get());
            state = expired.get().next();
            since = now;
            pendingUntil = null;
        }
        // 2) 再结算静默超时（设备失联后第一条迟到位置）
        Optional<FenceTransition> timedOut = FenceStateMachine.checkTimeout(state, snapshot.lastSeen(), tolerances, now);
        if (timedOut.isPresent()) {
            events.add(timedOut.get());
            state = timedOut.get().next();
            since = now;
        }
        // 3) 最后用新位置做一次转移
        FenceTransition transition = FenceStateMachine.accept(state, signedDistance, tolerances);
        if (transition.next() != state) {
            if (transition.hasEvent()) {
                events.add(transition);
            }
            state = transition.next();
            since = now;
            pendingUntil = FenceStateMachine.pendingDeadline(transition, signedDistance, tolerances, now);
        } else if (!isPending(state)) {
            pendingUntil = null;
        }
        // 注意：状态不变且仍处 PENDING 时，必须保留原来的 pendingUntil，
        // 否则每来一条位置都会把确认窗口往后推，EXITING_PENDING 永远不会到期。

        FenceStateSnapshot next = new FenceStateSnapshot(state, since, now,
                transition.derivedFrom(), pendingUntil, timestampMillis);
        return new Plan(next, events);
    }

    private void applyExpiry(String providerId, Fence fence, ResolvedTolerances tolerances,
                             Trackable trackable, Instant now) {
        Duration ttl = stateTtl(tolerances);
        for (int attempt = 0; attempt < CAS_ATTEMPTS; attempt++) {
            Optional<FenceStateSnapshot> existing = states.get(providerId, fence.id());
            if (existing.isEmpty()) {
                return;
            }
            FenceStateSnapshot snapshot = existing.get();
            var state = snapshot.state();
            Instant since = snapshot.since() == null ? now : snapshot.since();
            Instant pendingUntil = snapshot.pendingUntil();
            List<FenceTransition> events = new ArrayList<>();

            Optional<FenceTransition> expired = FenceStateMachine.checkPending(state, pendingUntil, now);
            if (expired.isPresent()) {
                events.add(expired.get());
                state = expired.get().next();
                since = now;
                pendingUntil = null;
            }
            Optional<FenceTransition> timedOut = FenceStateMachine.checkTimeout(state, snapshot.lastSeen(),
                    tolerances, now);
            if (timedOut.isPresent()) {
                events.add(timedOut.get());
                state = timedOut.get().next();
                since = now;
            }
            if (events.isEmpty()) {
                return;
            }
            String derivedFrom = events.get(events.size() - 1).derivedFrom();
            FenceStateSnapshot next = new FenceStateSnapshot(state, since, snapshot.lastSeen(),
                    derivedFrom, pendingUntil, snapshot.lastTsMillis());
            if (states.compareAndSet(providerId, fence.id(), snapshot, next, ttl)) {
                events.forEach(event -> publishFenceEvent(providerId, fence, trackable, event, now));
                return;
            }
        }
        log.warn("gave up expiring fence state for provider {} fence {} after {} attempts",
                providerId, fence.id(), CAS_ATTEMPTS);
    }

    private void evaluateCollisions(LocationMessage message, Trackable trackable, Instant now) {
        if (trackable == null || !trackable.collisionsEnabled() || !message.hasWgs84()) {
            return;
        }
        double radius = trackable.radius() == null ? 0d : Math.max(trackable.radius(), 0d);
        double[] meters = CollisionDetector.toMeters(message.wgs84()[0], message.wgs84()[1]);
        CollisionTracker.Subject subject = new CollisionTracker.Subject(trackable.id(), meters[0], meters[1],
                radius, message.floor(), message.wgs84()[0], message.wgs84()[1]);
        double hysteresis = trackable.exitTolerance() == null ? 0d : Math.max(trackable.exitTolerance(), 0d);
        List<CollisionTracker.CollisionSignal> signals =
                collisions.onPosition(subject, now, hysteresis, properties.collidingIntervalMs());
        signals.forEach(signal -> publishCollisionEvent(signal, now));
    }

    private void publishFenceEvent(String providerId, Fence fence, Trackable trackable,
                                   FenceTransition transition, Instant now) {
        FenceEventType type = transition.event();
        if (type == null) {
            return;
        }
        OffsetDateTime eventTime = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        FenceEvent event = new FenceEvent(
                UUID.randomUUID(),
                fence.id(),
                type,
                providerId,
                trackable == null ? null : trackable.id(),
                trackable == null ? null : List.of(trackable.id()),
                fence.foreignId(),
                type == FenceEventType.REGION_ENTRY ? eventTime : null,
                type == FenceEventType.REGION_EXIT ? eventTime : null,
                // 内部扩展放 properties：事件 schema 不要自创字段（§11.3）
                Map.of("derived_from", transition.derivedFrom() == null
                        ? FenceTransition.DERIVED_FROM_LOCATION
                        : transition.derivedFrom()));
        publisher.publishFenceEvent(event, providerId);
        log.debug("fence event: type={}, fence={}, provider={}, derivedFrom={}",
                type.wire(), fence.id(), providerId, transition.derivedFrom());
    }

    private void publishCollisionEvent(CollisionTracker.CollisionSignal signal, Instant now) {
        if (signal.first() == null || signal.second() == null) {
            return;
        }
        OffsetDateTime eventTime = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        Point midpoint = Point.of(
                (signal.first().longitude() + signal.second().longitude()) / 2.0,
                (signal.first().latitude() + signal.second().latitude()) / 2.0);
        CollisionEvent event = new CollisionEvent(
                UUID.randomUUID(),
                signal.type(),
                signal.startTime() == null ? null : OffsetDateTime.ofInstant(signal.startTime(), ZoneOffset.UTC),
                signal.endTime() == null ? null : OffsetDateTime.ofInstant(signal.endTime(), ZoneOffset.UTC),
                eventTime,
                List.of(toCollision(signal.first()), toCollision(signal.second())),
                mapper.valueToTree(midpoint),
                Double.isNaN(signal.centerDistanceMeters()) ? null : signal.centerDistanceMeters());
        // key 用有序对的第一方：同一对 trackable 落同一队列，START/END 不会颠倒
        publisher.publishCollisionEvent(event, signal.pair().first().toString());
        log.debug("collision event: type={}, pair={}|{}, distance={}",
                signal.type().wire(), signal.pair().first(), signal.pair().second(),
                signal.centerDistanceMeters());
    }

    private Collision toCollision(CollisionTracker.Subject subject) {
        // geometry 留空：碰撞体是"点 + 半径"，没有姿态就没有可靠的多边形摆放方式
        return new Collision(subject.trackableId().toString(), "trackable",
                Point.of(subject.longitude(), subject.latitude()), null, subject.floor());
    }

    private Duration stateTtl(ResolvedTolerances tolerances) {
        if (tolerances.timeoutDisabled()) {
            return Duration.ofSeconds(DEFAULT_STATE_TTL_SECONDS);
        }
        long seconds = Math.max(MIN_STATE_TTL_SECONDS, Math.round(tolerances.timeoutMs() / 1000.0 * 2));
        return Duration.ofSeconds(seconds);
    }

    private static boolean isPending(FenceState state) {
        return state == FenceState.ENTERING_PENDING || state == FenceState.EXITING_PENDING;
    }

    /** 一次位置处理的完整结果：要落的新状态 + 要发的事件。 */
    private record Plan(FenceStateSnapshot next, List<FenceTransition> events) {
    }
}
