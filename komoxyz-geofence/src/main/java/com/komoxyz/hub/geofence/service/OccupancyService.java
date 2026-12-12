package com.komoxyz.hub.geofence.service;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.geofence.domain.FenceIndex;
import com.komoxyz.hub.geofence.domain.FenceState;
import com.komoxyz.hub.geofence.domain.FenceStateSnapshot;
import com.komoxyz.hub.geofence.domain.FenceStateStore;
import com.komoxyz.hub.geofence.domain.FenceToleranceResolver;
import com.komoxyz.hub.geofence.domain.ResolvedTolerances;
import com.komoxyz.hub.geofence.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.geofence.repository.TrackableSnapshotRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 反查端点的读模型：把 {@code fence:state} 里的状态翻成规范要求的四个列表。
 *
 * <p><b>为什么放在 geofence 而不是 entity</b>：这四份数据完全由本服务产生 ——
 * 状态在 Redis（{@code fence:state}），围栏定义在内存索引，provider/trackable 快照本服务已在读。
 * 让 entity 实现就得让它直接读 geofence 的 Redis 契约（内部格式一改就跨模块静默错），
 * 或者反向调 HTTP（多一跳、多一个故障传播面）。网关把四条最具体的路径指到本服务即可，
 * 客户端看到的仍是 {@code /api/v1/fences/{id}/providers} 这样的标准路径。
 *
 * <p><b>什么算“在围栏内”</b>：只有 {@link FenceState#INSIDE}。
 * {@code ENTERING_PENDING} / {@code EXITING_PENDING} 是未决状态（确认窗口还没到期），
 * 规范描述用的是“currently considered as being inside”，未决不该被报成一个确定结论 ——
 * 否则客户端会看到“进入→（2 秒后）其实没进”的来回跳变。
 */
@Service
public class OccupancyService {

    private static final Logger log = LoggerFactory.getLogger(OccupancyService.class);

    private final FenceIndex index;
    private final FenceStateStore states;
    private final ProviderSnapshotRepository providers;
    private final TrackableSnapshotRepository trackables;
    private final Clock clock;

    public OccupancyService(FenceIndex index,
                            FenceStateStore states,
                            ProviderSnapshotRepository providers,
                            TrackableSnapshotRepository trackables,
                            Clock clock) {
        this.index = index;
        this.states = states;
        this.providers = providers;
        this.trackables = trackables;
        this.clock = clock;
    }

    /**
     * {@code GET /providers/{provider_id}/fences}
     *
     * @param spatialQuery 规范参数：{@code true} = 只看最后一次位置的空间判定，
     *                     忽略静默超时；{@code false}（缺省）= 超时视为已离开
     */
    public List<Fence> fencesOfProvider(String providerId, boolean spatialQuery) {
        Map<UUID, FenceStateSnapshot> snapshots = states.getProvider(providerId);
        Optional<LocationProvider> provider = providers.findById(providerId);
        if (snapshots.isEmpty() && provider.isEmpty()) {
            // 既没有围栏状态、也没有 provider 档案：这才叫 404。
            // 反过来（有状态没档案）必须返回 200 —— 现场先接线后建卡是常态，
            // 不能因为档案缺失就把一个真实在围栏里的人报成 404。
            throw HubException.notFound("provider " + providerId + " does not exist");
        }
        if (snapshots.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        Trackable trackable = trackables.findByProvider(providerId).orElse(null);
        List<Fence> result = new ArrayList<>();
        for (Map.Entry<UUID, FenceStateSnapshot> entry : snapshots.entrySet()) {
            Optional<Fence> fence = index.find(entry.getKey());
            if (fence.isEmpty()) {
                continue;
            }
            if (occupies(entry.getValue(), provider.orElse(null), trackable, fence.get(), spatialQuery, now)) {
                result.add(fence.get());
            }
        }
        return sortedFences(result);
    }

    /** {@code GET /trackables/{trackable_id}/fences} */
    public List<Fence> fencesOfTrackable(String trackableId, boolean spatialQuery) {
        Trackable trackable = trackables.findById(trackableId)
                .orElseThrow(() -> HubException.notFound("trackable " + trackableId + " does not exist"));
        List<String> providerIds = trackable.locationProviders();
        if (providerIds == null || providerIds.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        Set<UUID> fenceIds = new HashSet<>();
        for (String providerId : providerIds) {
            Optional<LocationProvider> provider = providers.findById(providerId);
            Map<UUID, FenceStateSnapshot> snapshots = states.getProvider(providerId);
            for (Map.Entry<UUID, FenceStateSnapshot> entry : snapshots.entrySet()) {
                Optional<Fence> fence = index.find(entry.getKey());
                if (fence.isEmpty()) {
                    continue;
                }
                if (occupies(entry.getValue(), provider.orElse(null), trackable, fence.get(), spatialQuery, now)) {
                    fenceIds.add(entry.getKey());
                }
            }
        }
        List<Fence> result = new ArrayList<>(fenceIds.size());
        for (UUID fenceId : fenceIds) {
            index.find(fenceId).ifPresent(result::add);
        }
        return sortedFences(result);
    }

    /** {@code GET /fences/{fence_id}/providers} */
    public List<LocationProvider> providersInFence(UUID fenceId, boolean spatialQuery) {
        Fence fence = index.find(fenceId)
                .orElseThrow(() -> HubException.notFound("fence " + fenceId + " does not exist"));
        Map<String, FenceStateSnapshot> byProvider = states.getFence(fenceId);
        if (byProvider.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        List<LocationProvider> result = new ArrayList<>();
        for (Map.Entry<String, FenceStateSnapshot> entry : byProvider.entrySet()) {
            Optional<LocationProvider> provider = providers.findById(entry.getKey());
            Trackable trackable = trackables.findByProvider(entry.getKey()).orElse(null);
            if (!occupies(entry.getValue(), provider.orElse(null), trackable, fence, spatialQuery, now)) {
                continue;
            }
            if (provider.isEmpty()) {
                // 规范响应是 LocationProvider 对象，没有档案就拼不出来。
                // 不能伪造一个只有 id 的对象：客户端会按 type 做分支，缺 type 直接解析失败。
                log.debug("provider {} is inside fence {} but has no provider document",
                        entry.getKey(), fenceId);
                continue;
            }
            result.add(provider.get());
        }
        result.sort(Comparator.comparing(LocationProvider::id));
        return result;
    }

    /** {@code GET /fences/{fence_id}/trackables} */
    public List<Trackable> trackablesInFence(UUID fenceId, boolean spatialQuery) {
        Fence fence = index.find(fenceId)
                .orElseThrow(() -> HubException.notFound("fence " + fenceId + " does not exist"));
        Map<String, FenceStateSnapshot> byProvider = states.getFence(fenceId);
        if (byProvider.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        Set<String> insideProviders = new LinkedHashSet<>();
        for (Map.Entry<String, FenceStateSnapshot> entry : byProvider.entrySet()) {
            Optional<LocationProvider> provider = providers.findById(entry.getKey());
            Trackable trackable = trackables.findByProvider(entry.getKey()).orElse(null);
            if (occupies(entry.getValue(), provider.orElse(null), trackable, fence, spatialQuery, now)) {
                insideProviders.add(entry.getKey());
            }
        }
        if (insideProviders.isEmpty()) {
            return List.of();
        }
        // trackable 自身没有位置，只能按“绑定的 provider 在不在围栏内”反查（走 ix_trackable_providers）
        return trackables.findByProviders(insideProviders).stream()
                .sorted(Comparator.comparing(this::trackableKey))
                .toList();
    }

    /**
     * 单条围栏状态是否算“此刻在内”。
     *
     * <p>{@code spatialQuery=true} 时直接信任状态机的结果：规范说“严格按最后上报位置判定”，
     * 也就是不管那条位置有多旧。缺省（{@code false}）要多做一次超时判断 ——
     * 扫描器每秒才跑一次，两次扫描之间状态可能已经是“该退出但还没退”，
     * 这时报“在内”会让客户端拿到一个最多晚 1 秒的错误结论。
     */
    private boolean occupies(FenceStateSnapshot snapshot, LocationProvider provider, Trackable trackable,
                             Fence fence, boolean spatialQuery, Instant now) {
        if (snapshot.state() != FenceState.INSIDE) {
            return false;
        }
        if (spatialQuery || snapshot.lastSeen() == null) {
            return true;
        }
        ResolvedTolerances tolerances = FenceToleranceResolver.resolve(provider, trackable, fence);
        if (tolerances.timeoutDisabled()) {
            return true;
        }
        return Duration.between(snapshot.lastSeen(), now).toMillis() <= tolerances.timeoutMs();
    }

    /**
     * 统一按 {@code id.toString()} 升序：UUID 的 {@code compareTo} 是有符号 64 位比较，
     * 顺序对不上字符串形式，客户端做 diff 时会看到“内容没变但顺序变了”。
     */
    private List<Fence> sortedFences(Collection<Fence> fences) {
        return fences.stream()
                .sorted(Comparator.comparing(fence -> fence.id() == null ? "" : fence.id().toString()))
                .toList();
    }

    private String trackableKey(Trackable trackable) {
        return trackable.id() == null ? "" : trackable.id().toString();
    }
}
