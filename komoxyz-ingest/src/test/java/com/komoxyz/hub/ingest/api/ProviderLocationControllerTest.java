package com.komoxyz.hub.ingest.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.ingest.config.IngestProperties;
import com.komoxyz.hub.ingest.domain.LatestLocationStore;
import com.komoxyz.hub.ingest.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.ingest.support.NormalizedLocationMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * provider 侧写端点的契约测试（不起 Spring 上下文）。
 *
 * <p>这里只测"边界行为"：写入 204、sensors 原样透传、路径与请求体的 provider_id 冲突。
 * 管线本身的行为在 {@code LocationPipelineTest} 里覆盖。
 */
class ProviderLocationControllerTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final IngestProperties properties = new IngestProperties(60, 300, 3600, 86400, false);

    private InMemoryStore store;
    private StubProviders providers;
    private ProviderLocationController controller;

    @BeforeEach
    void setUp() {
        store = new InMemoryStore();
        providers = new StubProviders(properties);
        controller = new ProviderLocationController(null, store, providers,
                new NormalizedLocationMapper(mapper), properties, mapper);
    }

    @Test
    @DisplayName("sensors 原样透传：任意嵌套 JSON 存进去，读出来逐字节相同")
    void sensorsAreStoredVerbatim() throws Exception {
        JsonNode body = mapper.readTree("""
                {"battery":{"level":87,"charging":false},"rssi":[-61,-62,-60],"vendor":{"x-extra":[1,2,{"k":"v"}]}}
                """);

        var response = controller.writeSensors("aa:bb:cc:dd:ee:01", body);

        assertEquals(204, response.getStatusCode().value());
        assertEquals(body.toString(), store.sensors.get("aa:bb:cc:dd:ee:01"), "中间不许做任何解析/重排");
        assertEquals(body, controller.readSensors("aa:bb:cc:dd:ee:01").getBody());
    }

    @Test
    @DisplayName("sensors 回落到实体快照：建档时写入的值也能读到")
    void sensorsFallBackToProviderSnapshot() throws Exception {
        providers.byId.put("p1", mapper.readValue("""
                {"id":"p1","type":"uwb","sensors":{"firmware":"1.2.3"}}
                """, LocationProvider.class));

        JsonNode body = controller.readSensors("p1").getBody();

        assertNotNull(body);
        assertEquals("1.2.3", body.get("firmware").asText());
    }

    @Test
    @DisplayName("sensors 两处都没有 → 204，不是 200 带空对象")
    void sensorsAbsentReturns204() {
        assertEquals(204, controller.readSensors("nobody").getStatusCode().value());
    }

    @Test
    @DisplayName("路径与请求体的 provider_id 不一致 → 400（不静默改写）")
    void providerIdMismatchIsRejected() throws Exception {
        Location location = mapper.readValue("""
                {"position":{"type":"Point","coordinates":[8.0,50.0]},"source":"site-a",
                 "provider_type":"uwb","provider_id":"other-device"}
                """, Location.class);

        HubException ex = assertThrows(HubException.class,
                () -> controller.writeLocation("aa:bb:cc:dd:ee:01", location, false));

        assertEquals(400, ex.status());
        assertTrue(ex.getMessage().contains("must match"), ex.getMessage());
    }

    @Test
    @DisplayName("严格模式：未知 provider 写位置 404，且校验发生在管线之前")
    void unknownProviderIsRejectedWhenStrict() throws Exception {
        IngestProperties strict = new IngestProperties(60, 300, 3600, 86400, true);
        StubProviders snapshots = new StubProviders(strict);
        // pipeline 传 null：若校验没提前拦下就会 NPE，这本身也是断言
        ProviderLocationController strictController = new ProviderLocationController(
                null, store, snapshots, new NormalizedLocationMapper(mapper), strict, mapper);
        Location location = mapper.readValue("""
                {"position":{"type":"Point","coordinates":[8.0,50.0]},"source":"site-a",
                 "provider_type":"uwb"}
                """, Location.class);

        HubException ex = assertThrows(HubException.class,
                () -> strictController.writeLocation("ghost", location, false));

        assertEquals(404, ex.status());
    }

    @Test
    @DisplayName("严格模式：未知 provider 读 sensors → 404（与空态 204 区分）")
    void unknownProviderSensorsReturns404WhenStrict() {
        IngestProperties strict = new IngestProperties(60, 300, 3600, 86400, true);
        StubProviders snapshots = new StubProviders(strict);
        ProviderLocationController strictController = new ProviderLocationController(
                null, store, snapshots, new NormalizedLocationMapper(mapper), strict, mapper);

        HubException ex = assertThrows(HubException.class, () -> strictController.readSensors("ghost"));

        assertEquals(404, ex.status());
    }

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
}
