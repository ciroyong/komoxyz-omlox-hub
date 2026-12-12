package com.komoxyz.hub.ingest.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.Proximity;
import com.komoxyz.hub.common.model.rule.LocatingRule;
import com.komoxyz.hub.common.model.rule.RuleSet;
import com.komoxyz.hub.ingest.config.IngestProperties;
import com.komoxyz.hub.ingest.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.ingest.repository.TrackableSnapshotRepository;
import com.komoxyz.hub.ingest.repository.ZoneSnapshotRepository;
import com.komoxyz.hub.ingest.support.NormalizedLocationMapper;
import com.komoxyz.hub.ingest.support.NormalizedLocationMessage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 七步管线的语义测试（不启 Spring / Mongo / Redis / RocketMQ）。
 *
 * <p>重点是那几条"错了不会报错、只会静默算错"的规则：crs 缺省、幂等丢弃不改 last_ts、
 * 有规则无命中必须丢弃、以及<b>坐标一个字节都不许被平滑</b>。
 */
class LocationPipelineTest {

    private static final String PROVIDER = "aa:bb:cc:dd:ee:01";
    private static final String ZONE_GCP = "11111111-1111-1111-1111-111111111111";
    private static final String ZONE_PROX = "22222222-2222-2222-2222-222222222222";
    private static final String TRACKABLE_ID = "33333333-3333-3333-3333-333333333333";

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final IngestProperties properties = new IngestProperties(60, 300, 3600, 86400, false);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-11T10:00:00Z"), ZoneOffset.UTC);

    private InMemoryStore store;
    private CapturingPublisher publisher;
    private StubZones zones;
    private StubProviders providers;
    private StubTrackables trackables;
    private StubRuleSetSource ruleSets;
    private LocationPipeline pipeline;

    @BeforeEach
    void setUp() throws Exception {
        store = new InMemoryStore();
        publisher = new CapturingPublisher();
        zones = new StubZones(properties);
        providers = new StubProviders(properties);
        trackables = new StubTrackables(properties);
        ruleSets = new StubRuleSetSource();
        CrsWhitelist whitelist = CrsWhitelist.defaults();
        pipeline = new LocationPipeline(whitelist, new DefaultCrsService(whitelist, null), new ZoneResolver(zones),
                providers, trackables, new DedupGuard(store), store, ruleSets, publisher,
                new NormalizedLocationMapper(mapper), properties, clock);

        zones.byId.put(ZONE_GCP, zone("""
                {"id":"%s","foreign_id":"site-a","type":"uwb","transformation_type":"gcp",
                 "ground_control_points":[[8.0,50.0,0,0],[8.001,50.0,100,0],[8.0,50.001,0,100]]}
                """.formatted(ZONE_GCP)));
        zones.byForeignId.put("site-a", zones.byId.get(ZONE_GCP));
        zones.byId.put(ZONE_PROX, zone("""
                {"id":"%s","type":"rfid","transformation_type":"proximity",
                 "position":{"type":"Point","coordinates":[8.5,50.5]},"radius":3.0}
                """.formatted(ZONE_PROX)));
        zones.byForeignId.put("zone-rfid", zones.byId.get(ZONE_PROX));
    }

    @Test
    @DisplayName("crs 缺省走 local：用 zone 的仿射变换，而不是把 local 值当经纬度直通")
    void crsDefaultsToLocalAndUsesZoneTransformation() throws Exception {
        Location location = location("site-a", null, 50.0, 25.0, "2026-12-11T09:59:59Z");

        PipelineResult result = pipeline.process(location, IngestSource.REST);

        assertTrue(result.isAccepted());
        // 控制点：lon = 8.0 + x*1e-5，lat = 50.0 + y*1e-5
        assertArrayEquals(new double[]{8.0005, 50.00025}, result.message().wgs84(), 1e-9);
        assertArrayEquals(new double[]{50.0, 25.0}, result.message().local(), 1e-12);
        assertEquals(ZONE_GCP, result.message().zoneId());
        assertEquals("local", result.message().originalCrs());
    }

    @Test
    @DisplayName("local 坐标解析不到 zone → 422，且消息里说清是 zone 的问题")
    void localWithoutZoneIsUnprocessable() throws Exception {
        Location location = location("no-such-zone", "local", 1.0, 2.0, "2026-12-11T09:59:59Z");

        HubException ex = assertThrows(HubException.class, () -> pipeline.process(location, IngestSource.REST));

        assertEquals(422, ex.status());
        assertTrue(ex.getMessage().contains("requires a resolvable zone"), ex.getMessage());
        assertTrue(publisher.messages.isEmpty());
    }

    @Test
    @DisplayName("乱序丢弃：更小的时间戳不进管线，last_ts 保持原值")
    void outOfOrderIsDroppedAndLastTimestampKept() throws Exception {
        pipeline.process(location("site-a", null, 1.0, 1.0, "2026-12-11T09:59:58Z"), IngestSource.REST);
        long firstTs = store.lastTs.get(PROVIDER);

        PipelineResult second = pipeline.process(
                location("site-a", null, 2.0, 2.0, "2026-12-11T09:59:57Z"), IngestSource.REST);

        assertEquals(PipelineResult.Status.DROPPED, second.status());
        assertEquals("out-of-order", second.reason());
        assertEquals(firstTs, store.lastTs.get(PROVIDER), "丢弃绝不能推高 last_ts");
        assertEquals(1, publisher.messages.size());
    }

    @Test
    @DisplayName("重复丢弃：时间戳相等也丢（同一条数据重发）")
    void duplicateTimestampIsDropped() throws Exception {
        pipeline.process(location("site-a", null, 1.0, 1.0, "2026-12-11T09:59:58Z"), IngestSource.REST);

        PipelineResult again = pipeline.process(
                location("site-a", null, 1.0, 1.0, "2026-12-11T09:59:58Z"), IngestSource.REST);

        assertEquals("out-of-order", again.reason());
        assertEquals(1, publisher.messages.size());
    }

    @Test
    @DisplayName("force_location_update 跳过幂等：更旧的时间戳也被处理")
    void forceSkipsIdempotency() throws Exception {
        pipeline.process(location("site-a", null, 1.0, 1.0, "2026-12-11T09:59:58Z"), IngestSource.REST);

        PipelineResult forced = pipeline.process(
                location("site-a", null, 2.0, 2.0, "2026-12-11T09:59:57Z"), IngestSource.REST, true);

        assertTrue(forced.isAccepted());
        assertEquals(2, publisher.messages.size());
    }

    @Test
    @DisplayName("择优命中：priority 高者先命中，位置归属到该 trackable")
    void ruleMatchAcceptsAndAssociatesTrackable() throws Exception {
        trackables.byProvider.put(PROVIDER, trackable());
        ruleSets.rules = new RuleSet(List.of(
                new LocatingRule("provider_id = 'someone-else'", 100),
                new LocatingRule("accuracy < 5 AND provider_id = '" + PROVIDER + "'", 10)));

        PipelineResult result = pipeline.process(
                location("site-a", null, 1.0, 1.0, "2026-12-11T09:59:58Z"), IngestSource.REST);

        assertTrue(result.isAccepted());
        assertEquals(TRACKABLE_ID, result.message().trackableId());
    }

    @Test
    @DisplayName("择优未命中：有规则但没命中 → 丢弃，不是默认接受")
    void noRuleMatchedIsDropped() throws Exception {
        trackables.byProvider.put(PROVIDER, trackable());
        ruleSets.rules = new RuleSet(List.of(new LocatingRule("provider_id = 'someone-else'", 10)));

        PipelineResult result = pipeline.process(
                location("site-a", null, 1.0, 1.0, "2026-12-11T09:59:58Z"), IngestSource.REST);

        assertEquals("no-rule-matched", result.reason());
        assertTrue(publisher.messages.isEmpty());
        assertTrue(store.latest.isEmpty(), "被丢弃的位置不能落热态");
    }

    @Test
    @DisplayName("空规则集：全部接受（不做限制，而不是全部丢弃）")
    void emptyRuleSetAccepts() throws Exception {
        ruleSets.rules = new RuleSet(List.of());

        PipelineResult result = pipeline.process(
                location("site-a", null, 1.0, 1.0, "2026-12-11T09:59:58Z"), IngestSource.REST);

        assertTrue(result.isAccepted());
    }

    @Test
    @DisplayName("不融合：两条报文的输出坐标与输入逐字节相等")
    void coordinatesAreNeverSmoothed() throws Exception {
        Location first = location("gps-zone", "EPSG:4326", 8.0000011, 50.0000013, "2026-12-11T09:59:58Z");
        Location second = location("gps-zone", "EPSG:4326", 8.0000019, 50.0000021, "2026-12-11T09:59:59Z");

        PipelineResult a = pipeline.process(first, IngestSource.REST);
        PipelineResult b = pipeline.process(second, IngestSource.REST);

        assertArrayEquals(new double[]{8.0000011, 50.0000013}, a.message().wgs84(), 0d);
        assertArrayEquals(new double[]{8.0000019, 50.0000021}, b.message().wgs84(), 0d);
        assertEquals("EPSG:4326", a.message().originalCrs());
        assertNull(a.message().local(), "非 local 上报没有可回溯的 local 值");
    }

    @Test
    @DisplayName("proximity：无坐标也能产出，位置与精度来自 zone")
    void proximityDerivesPositionFromZone() throws Exception {
        Proximity proximity = mapper.readValue("""
                {"source":"zone-rfid","provider_type":"rfid","provider_id":"%s",
                 "timestamp_generated":"2026-12-11T09:59:58Z"}
                """.formatted(PROVIDER), Proximity.class);

        PipelineResult result = pipeline.processProximity(proximity);

        assertTrue(result.isAccepted());
        NormalizedLocationMessage message = result.message();
        assertArrayEquals(new double[]{8.5, 50.5}, message.wgs84(), 0d);
        assertEquals("PROXIMITY", message.derivedFrom());
        assertEquals("rfid", message.providerType());
        assertEquals(3.0, message.accuracy(), 1e-12);
        assertEquals(ZONE_PROX, message.zoneId());
        assertNotNull(store.latest.get(PROVIDER), "接近型也要落热态");
    }

    @Test
    @DisplayName("proximity：provider_type=uwb 在反序列化阶段就报错，HTTP 层映射成 400")
    void proximityRejectsUwbProviderType() {
        String body = """
                {"source":"zone-rfid","provider_type":"uwb","provider_id":"p1"}
                """;

        // Jackson 把枚举 from() 的 IllegalArgumentException 包成 ValueInstantiationException，
        // Controller 层再包成 HttpMessageNotReadableException → HubExceptionHandler 回 400
        ValueInstantiationException ex = assertThrows(ValueInstantiationException.class,
                () -> mapper.readValue(body, Proximity.class));
        assertTrue(ex.getMessage().contains("unknown proximity provider type: uwb"), ex.getMessage());
    }

    @Test
    @DisplayName("顺序消息：所有投递都以 provider_id 作为 hashKey")
    void everyMessageUsesProviderIdAsOrderingKey() throws Exception {
        Instant base = Instant.parse("2026-12-11T09:00:00Z");
        for (int i = 0; i < 100; i++) {
            pipeline.process(location("site-a", null, i, i, base.plusSeconds(i).toString()), IngestSource.REST);
        }

        assertEquals(100, publisher.keys.size());
        assertTrue(publisher.keys.stream().allMatch(PROVIDER::equals));
    }

    // ------------------------------------------------------------------ fixtures

    private Location location(String source, String crs, double x, double y, String generated) throws Exception {
        String json = """
                {"position":{"type":"Point","coordinates":[%s,%s]},"source":"%s","provider_type":"uwb",
                 "provider_id":"%s","timestamp_generated":"%s","accuracy":1.5%s}
                """.formatted(x, y, source, PROVIDER, generated, crs == null ? "" : ", \"crs\":\"" + crs + "\"");
        return mapper.readValue(json, Location.class);
    }

    private Zone zone(String json) throws Exception {
        return mapper.readValue(json, Zone.class);
    }

    private Trackable trackable() throws Exception {
        return mapper.readValue("""
                {"id":"%s","type":"omlox","location_providers":["%s"],"fence_timeout":120}
                """.formatted(TRACKABLE_ID, PROVIDER), Trackable.class);
    }

    // -------------------------------------------------------------------- fakes

    /** 内存版热态：语义与 Redis 实现一致，只是没有 TTL。 */
    private static final class InMemoryStore implements LatestLocationStore {

        private final Map<String, Long> lastTs = new HashMap<>();
        private final Map<String, Location> latest = new HashMap<>();
        private final Map<String, String> sensors = new HashMap<>();

        @Override
        public Optional<Long> lastTimestampMillis(String providerId) {
            return Optional.ofNullable(lastTs.get(providerId));
        }

        @Override
        public void rememberTimestamp(String providerId, long epochMillis, long ttlSeconds) {
            lastTs.put(providerId, epochMillis);
        }

        @Override
        public void saveLatest(String providerId, Location location, long ttlSeconds) {
            latest.put(providerId, location);
        }

        @Override
        public void deleteProvider(String providerId) {
            lastTs.remove(providerId);
            latest.remove(providerId);
            sensors.remove(providerId);
        }

        @Override
        public void deleteAll() {
            lastTs.clear();
            latest.clear();
            sensors.clear();
        }

        @Override
        public void saveSensors(String providerId, String rawJson, long ttlSeconds) {
            sensors.put(providerId, rawJson);
        }

        @Override
        public String findSensors(String providerId) {
            return sensors.get(providerId);
        }
    }

    private static final class CapturingPublisher implements LocationPublisher {

        private final List<String> keys = new ArrayList<>();
        private final List<NormalizedLocationMessage> messages = new ArrayList<>();

        @Override
        public void publish(NormalizedLocationMessage message, String hashKey) {
            messages.add(message);
            keys.add(hashKey);
        }
    }

    private static final class StubZones extends ZoneSnapshotRepository {

        private final Map<String, Zone> byId = new HashMap<>();
        private final Map<String, Zone> byForeignId = new HashMap<>();

        private StubZones(IngestProperties properties) {
            super(null, null, properties);
        }

        @Override
        public Optional<Zone> findById(String id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public Optional<Zone> findByForeignId(String foreignId) {
            return Optional.ofNullable(byForeignId.get(foreignId));
        }
    }

    private static final class StubProviders extends ProviderSnapshotRepository {

        private final Map<String, LocationProvider> byId = new HashMap<>();

        private StubProviders(IngestProperties properties) {
            super(null, null, properties);
        }

        @Override
        public Optional<LocationProvider> findById(String providerId) {
            return Optional.ofNullable(byId.get(providerId));
        }
    }

    private static final class StubTrackables extends TrackableSnapshotRepository {

        private final Map<String, Trackable> byProvider = new HashMap<>();

        private StubTrackables(IngestProperties properties) {
            super(null, null, properties);
        }

        @Override
        public Optional<Trackable> findByProvider(String providerId) {
            return Optional.ofNullable(byProvider.get(providerId));
        }
    }

    private static final class StubRuleSetSource implements RuleSetSource {

        private RuleSet rules = new RuleSet(List.of());

        @Override
        public RuleSet resolve(Trackable trackable) {
            return rules;
        }

        @Override
        public void invalidate() {
            // 单测里没有缓存
        }
    }
}
