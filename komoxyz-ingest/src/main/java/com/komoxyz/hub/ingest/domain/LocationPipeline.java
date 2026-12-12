package com.komoxyz.hub.ingest.domain;

import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.Proximity;
import com.komoxyz.hub.common.model.rule.LocatingRule;
import com.komoxyz.hub.common.model.rule.RuleSet;
import com.komoxyz.hub.common.rule.LocationContext;
import com.komoxyz.hub.common.rule.RuleSetEvaluator;
import com.komoxyz.hub.ingest.config.IngestProperties;
import com.komoxyz.hub.ingest.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.ingest.repository.TrackableSnapshotRepository;
import com.komoxyz.hub.ingest.support.NormalizedLocationMapper;
import com.komoxyz.hub.ingest.support.NormalizedLocationMessage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * 七步管线：<b>所有接入通道的唯一入口</b>（REST / MQTT / WS / RPC）。
 *
 * <p>顺序不可调换：解析 crs → 解析 zone → 幂等 → 变换 → 择优 → 落热态 → 投递。
 * 尤其是"幂等"必须在"变换"之前 —— 变换是最贵的一步（仿射解 + 投影），
 * 把重复点算完再丢是纯粹的浪费。
 *
 * <p><b>这里没有、也不许有任何融合算法。</b>加权平均、卡尔曼、滑窗属于上游定位引擎。
 * hub 只能按 {@code LocatingRule} 的 priority 择优：命中与否只决定"这条位置是否被采纳 /
 * 归属哪个 trackable"，一个字节都不要改 {@code wgs84} 的值。
 */
public final class LocationPipeline {

    private static final String OUT_OF_ORDER = "out-of-order";
    private static final String NO_RULE_MATCHED = "no-rule-matched";

    private static final Logger log = LoggerFactory.getLogger(LocationPipeline.class);

    private final CrsWhitelist whitelist;
    private final CrsService crsService;
    private final ZoneResolver zoneResolver;
    private final ProviderSnapshotRepository providers;
    private final TrackableSnapshotRepository trackables;
    private final DedupGuard dedupGuard;
    private final LatestLocationStore store;
    private final RuleSetSource ruleSetSource;
    private final LocationPublisher publisher;
    private final NormalizedLocationMapper messages;
    private final IngestProperties properties;
    private final Clock clock;

    public LocationPipeline(CrsWhitelist whitelist, CrsService crsService, ZoneResolver zoneResolver,
                            ProviderSnapshotRepository providers, TrackableSnapshotRepository trackables,
                            DedupGuard dedupGuard, LatestLocationStore store, RuleSetSource ruleSetSource,
                            LocationPublisher publisher, NormalizedLocationMapper messages,
                            IngestProperties properties, Clock clock) {
        this.whitelist = whitelist;
        this.crsService = crsService;
        this.zoneResolver = zoneResolver;
        this.providers = providers;
        this.trackables = trackables;
        this.dedupGuard = dedupGuard;
        this.store = store;
        this.ruleSetSource = ruleSetSource;
        this.publisher = publisher;
        this.messages = messages;
        this.properties = properties;
        this.clock = clock;
    }

    public PipelineResult process(Location in, IngestSource source) {
        return process(in, source, false);
    }

    /**
     * @param force {@code force_location_update=true}：跳过第 3 步（幂等），强制重算重投
     */
    public PipelineResult process(Location in, IngestSource source, boolean force) {
        if (in == null) {
            throw HubException.badRequest("location body is required");
        }
        if (in.providerId() == null || in.providerId().isBlank()) {
            throw HubException.badRequest("provider_id is required");
        }
        PipelineContext context = resolveContext(in);

        // 3. 幂等与乱序：相等也丢（同一条数据重发），且丢弃时绝不更新 last_ts
        if (!dedupGuard.accepts(in.providerId(), context.timestampMillis(), force)) {
            log.debug("dropped location from {} ({}): timestamp={} is not newer than last accepted",
                    in.providerId(), source, context.generated());
            return PipelineResult.dropped(OUT_OF_ORDER);
        }

        // 4. 坐标变换：crs 决定走 zone 的四态变换还是 proj4j 投影
        Point wgs84 = crsService.toWgs84(in.position(), context.crs(), context.zone(),
                context.zone() == null || context.zone().needsTransformation());

        // 5. 择优：空规则集 = 接受；有规则但无命中 = 丢弃；命中只决定归属，不改坐标
        RuleSet rules = ruleSetSource.resolve(context.trackable());
        LocatingRule hit = RuleSetEvaluator.firstMatch(rules, LocationContext.of(in, clock.instant()));
        if (hit == null && !rules.isEmpty()) {
            log.debug("dropped location from {} ({}): no locating rule matched", in.providerId(), source);
            return PipelineResult.dropped(NO_RULE_MATCHED);
        }

        // 6. 落热态：loc:latest 存规范 Location（WGS84），TTL = 3 × fence_timeout
        long ttlSeconds = locationTtlSeconds(context.provider(), context.trackable());
        store.saveLatest(in.providerId(), messages.toHotState(in, wgs84, context.generated()), ttlSeconds);

        // 7. 投递：顺序消息，key = provider_id
        //    原样回显上报的 crs（含缺省 local），不写白名单内部的大写形式
        NormalizedLocationMessage message = messages.toMessage(in, wgs84, in.effectiveCrs(), context.zone(),
                context.trackable(), context.generated(), providerTypeWire(in, context.provider()),
                NormalizedLocationMapper.DERIVED_LOCATION);
        publisher.publish(message, in.providerId());

        // last_ts 在投递成功之后才写：先写会让"发送失败 + 客户端重传"的同一条数据被自己丢掉
        store.rememberTimestamp(in.providerId(), context.timestampMillis(), properties.lastTsTtlSeconds());

        if (log.isDebugEnabled()) {
            log.debug("accepted {} from {} ({}): zone={}, trackable={}, wgs84=[{}, {}]",
                    hit == null ? "rule-free" : "matched", in.providerId(), source,
                    message.zoneId(), message.trackableId(), message.wgs84()[0], message.wgs84()[1]);
        }
        return PipelineResult.accepted(message);
    }

    /**
     * Proximity 路径：没有坐标，位置由 zone 的 position 补全。
     *
     * <p>与 Location 的四点差异：不解析上报坐标（没有）、不做变换、不参与择优、
     * 消息带 {@code derivedFrom=PROXIMITY}。幂等仍然生效 —— 重复的"读到"事件
     * 会在地理围栏里制造重复的 ENTER。
     */
    public PipelineResult processProximity(Proximity in) {
        if (in == null) {
            throw HubException.badRequest("proximity body is required");
        }
        if (in.providerId() == null || in.providerId().isBlank()) {
            throw HubException.badRequest("provider_id is required");
        }
        if (in.providerType() == null) {
            // uwb/gps 之类走到这里说明客户端用错了端点：它们是带坐标的 Location
            throw HubException.badRequest("provider_type is required for proximity");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime generated = in.timestampGenerated() == null ? now : in.timestampGenerated();
        long timestampMillis = generated.toInstant().toEpochMilli();

        Zone zone = zoneResolver.resolve(in.source()).orElseThrow(() -> HubException.unprocessable(
                "proximity source '" + in.source() + "' does not resolve to a zone"));
        if (zone.position() == null) {
            throw HubException.unprocessable("proximity zone " + zone.id() + " has no position");
        }
        if (!dedupGuard.accepts(in.providerId(), timestampMillis, false)) {
            return PipelineResult.dropped(OUT_OF_ORDER);
        }

        ProviderType providerType = ProviderType.from(in.providerType().wire());
        LocationProvider provider = providers.findById(in.providerId()).orElse(null);
        Trackable trackable = trackables.findByProvider(in.providerId()).orElse(null);
        // accuracy 缺省用 zone 的 radius：接近型上报的"精度"就是读到范围
        double accuracy = in.accuracy() != null ? in.accuracy() : (zone.radius() == null ? 0d : zone.radius());

        Location hotState = messages.proximityHotState(in, zone.position(), providerType, accuracy, generated);
        store.saveLatest(in.providerId(), hotState, locationTtlSeconds(provider, trackable));

        NormalizedLocationMessage message = messages.toMessage(hotState, zone.position(),
                CrsWhitelist.WGS84, zone, trackable, generated, providerType.wire(),
                NormalizedLocationMapper.DERIVED_PROXIMITY);
        publisher.publish(message, in.providerId());
        store.rememberTimestamp(in.providerId(), timestampMillis, properties.lastTsTtlSeconds());

        log.debug("accepted proximity from {} at zone {}, trackable={}",
                in.providerId(), zone.id(), message.trackableId());
        return PipelineResult.accepted(message);
    }

    /** 步骤 1、2：白名单校验 + zone 解析。 */
    private PipelineContext resolveContext(Location in) {
        String crs = whitelist.require(in.effectiveCrs());
        Zone zone = zoneResolver.resolve(in.source()).orElse(null);
        if (zone == null && CrsWhitelist.LOCAL.equals(crs)) {
            // local 没有 zone 就无从变换；若默默当 4326 落库，坐标全错且零报错
            throw HubException.unprocessable("location source '" + in.source()
                    + "' does not resolve to a zone: local coordinate requires a resolvable zone");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime generated = in.timestampGenerated() == null ? now : in.timestampGenerated();
        LocationProvider provider = providers.findById(in.providerId()).orElse(null);
        Trackable trackable = trackables.findByProvider(in.providerId()).orElse(null);
        return new PipelineContext(in, crs, zone, generated, generated.toInstant().toEpochMilli(),
                provider, trackable);
    }

    /** 取值链：provider.fence_timeout > trackable.fence_timeout > 配置缺省。 */
    private long locationTtlSeconds(LocationProvider provider, Trackable trackable) {
        Double timeout = null;
        if (provider != null && provider.fenceTimeout() != null) {
            timeout = provider.fenceTimeout();
        } else if (trackable != null) {
            timeout = trackable.fenceTimeout();
        }
        return properties.locationTtlSeconds(timeout);
    }

    private static String providerTypeWire(Location in, LocationProvider provider) {
        if (in.providerType() != null) {
            return in.providerType().wire();
        }
        return provider == null || provider.type() == null ? null : provider.type().wire();
    }

}
