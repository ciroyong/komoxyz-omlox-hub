package com.komoxyz.hub.gateway;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 路由表顺序与归属的回归测试：直接读生产 {@code application.yml}，按 Gateway 的
 * "第一个命中即停" 规则用 {@link PathPattern} 逐条匹配。
 *
 * <p>不启动 Nacos / 下游服务 —— 这里要守的是"具体路径排在通配之前"和
 * {@code /trackables/<id>/locations} 归 history 这两件事，跟服务是否在线无关。
 */
class RouteTableTest {

    private static final PathPatternParser PARSER = new PathPatternParser();

    private static List<Route> routes;

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void loadRoutes() throws Exception {
        try (InputStream in = new ClassPathResource("application.yml").getInputStream()) {
            Map<String, Object> root = new Yaml().load(in);
            Map<String, Object> spring = (Map<String, Object>) root.get("spring");
            Map<String, Object> cloud = (Map<String, Object>) spring.get("cloud");
            Map<String, Object> gateway = (Map<String, Object>) cloud.get("gateway");
            List<Map<String, Object>> raw = (List<Map<String, Object>>) gateway.get("routes");

            routes = new ArrayList<>();
            for (Map<String, Object> entry : raw) {
                List<String> predicates = (List<String>) entry.get("predicates");
                List<PathPattern> patterns = new ArrayList<>();
                for (String predicate : predicates) {
                    if (predicate.startsWith("Path=")) {
                        for (String pattern : predicate.substring("Path=".length()).split(",")) {
                            patterns.add(PARSER.parse(pattern.trim()));
                        }
                    }
                }
                routes.add(new Route((String) entry.get("id"), (String) entry.get("uri"), patterns));
            }
        }
        assertNotNull(routes, "application.yml 未解析到 spring.cloud.gateway.routes");
    }

    @Test
    void hasEightRoutesInOrder() {
        // history-trackable / history-fence / geofence-occupancy / ingest-sensors /
        // ingest-write / stream-ws / ops / entity
        assertEquals(8, routes.size());
    }

    @Test
    void trackableLocationHistoryGoesToHistoryNotEntity() {
        assertEquals("history-trackable", firstMatch("/api/v1/trackables/8f2c8b1e-0000-4000-8000-000000000001/locations"));
    }

    @Test
    void trackableCrudStillGoesToEntity() {
        assertEquals("entity", firstMatch("/api/v1/trackables/8f2c8b1e-0000-4000-8000-000000000001"));
    }

    @Test
    void trackableRulesAreNotSwallowedByHistoryRoute() {
        assertEquals("entity", firstMatch("/api/v1/trackables/rules/locating"));
    }

    @Test
    void fenceHistoryGoesToHistory() {
        assertEquals("history-fence", firstMatch("/api/v1/fences/f1/locations"));
        assertEquals("history-fence", firstMatch("/api/v1/fences/f1/motions"));
    }

    @Test
    void occupancyLookupsGoToGeofence() {
        assertEquals("geofence-occupancy", firstMatch("/api/v1/fences/f1/providers"));
        assertEquals("geofence-occupancy", firstMatch("/api/v1/providers/p1/fences"));
        assertEquals("geofence-occupancy", firstMatch("/api/v1/trackables/t1/fences"));
    }

    @Test
    void sensorsAndWritesGoToIngest() {
        assertEquals("ingest-sensors", firstMatch("/api/v1/providers/p1/sensors"));
        assertEquals("ingest-write", firstMatch("/api/v1/providers/locations"));
        assertEquals("ingest-write", firstMatch("/api/v1/providers/p1/location"));
    }

    @Test
    void opsEndpointsAreNotSwallowedByEntity() {
        assertEquals("ops", firstMatch("/api/v1/health"));
        assertEquals("ops", firstMatch("/api/v1/version"));
        assertEquals("ops", firstMatch("/api/v1/adapters/cisco"));
        assertEquals("ops", firstMatch("/api/v1/validator/location"));
    }

    @Test
    void retiredOpsGroupsHaveNoRoute() {
        // 单租户定性与用量报表下线后，网关不再有对应的 Path 谓词：请求在网关直接 404
        assertNull(firstMatch("/api/v1/license/info"));
        assertNull(firstMatch("/api/v1/stats/consumption/current"));
    }

    @Test
    void webSocketGoesToStream() {
        assertEquals("stream-ws", firstMatch("/api/v1/ws/socket"));
    }

    @Test
    void zoneCrudFallsBackToEntity() {
        assertEquals("entity", firstMatch("/api/v1/zones/z1"));
    }

    @Test
    void everyRoutePointsAtAKnownService() {
        assertTrue(routes.stream().allMatch(route -> route.uri().startsWith("lb://komoxyz-")));
    }

    private static String firstMatch(String path) {
        PathContainer container = PathContainer.parsePath(path);
        for (Route route : routes) {
            if (route.patterns().stream().anyMatch(pattern -> pattern.matches(container))) {
                return route.id();
            }
        }
        return null;
    }

    private record Route(String id, String uri, List<PathPattern> patterns) {
    }
}
