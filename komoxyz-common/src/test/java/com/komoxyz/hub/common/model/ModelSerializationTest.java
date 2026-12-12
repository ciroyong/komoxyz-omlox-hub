package com.komoxyz.hub.common.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.patch.JsonPatch;
import com.komoxyz.hub.common.model.rule.LocatingRule;
import com.komoxyz.hub.common.model.rule.RuleSet;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 序列化形状必须与规范一致：snake_case、null 不输出、RuleSet 是数组、
 * JsonPatch.value 保留原始类型、Fence.region 是裸 GeoJSON。
 */
class ModelSerializationTest {

    private final ObjectMapper mapper = new ObjectMapper()
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @Test
    void locationSerializesWithSpecFieldNamesAndOmitsNulls() throws Exception {
        Location location = new Location(
                Point.of(121.5, 31.2), "zone-1", ProviderType.BLE_AOA, "aa:bb:cc:dd:ee:ff",
                null, null, null, null, 0.4, 3, null, null, null, null, null, null, null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(location));

        assertThat(json.has("provider_type")).isTrue();
        assertThat(json.get("provider_type").asText()).isEqualTo("ble-aoa");
        assertThat(json.has("timestamp_generated")).isFalse();
        assertThat(json.has("timestamp_sent")).isFalse();
        assertThat(json.get("floor").asInt()).isEqualTo(3);
        assertThat(json.get("position").get("type").asText()).isEqualTo("Point");
    }

    @Test
    void ruleSetSerializesAsBareArray() throws Exception {
        RuleSet rules = new RuleSet(List.of(
                new LocatingRule("accuracy < 1", 10),
                new LocatingRule("type == 'uwb'", 5)));

        String json = mapper.writeValueAsString(rules);

        assertThat(json).startsWith("[");
        JsonNode array = mapper.readTree(json);
        assertThat(array.isArray()).isTrue();
        assertThat(array.get(0).get("priority").asInt()).isEqualTo(10);
    }

    @Test
    void ruleSetDeserializesFromBareArray() throws Exception {
        RuleSet rules = mapper.readValue(
                "[{\"expression\":\"floor in [1,2]\",\"priority\":7}]", RuleSet.class);
        assertThat(rules.rules()).hasSize(1);
        assertThat(rules.rules().get(0).priority()).isEqualTo(7);
    }

    @Test
    void jsonPatchValueKeepsJsonType() throws Exception {
        List<JsonPatch> patches = mapper.readValue(
                "[{\"op\":\"replace\",\"path\":\"/floor\",\"value\":3},"
                        + "{\"op\":\"add\",\"path\":\"/properties/x\",\"value\":{\"a\":true}}]",
                new TypeReference<List<JsonPatch>>() {
                });

        assertThat(patches.get(0).value().isInt()).isTrue();
        assertThat(patches.get(0).value().asInt()).isEqualTo(3);
        assertThat(patches.get(1).value().isObject()).isTrue();
    }

    @Test
    void fenceRegionIsBareGeojsonBothWays() throws Exception {
        String pointFence = """
                {"id":"00000000-0000-0000-0000-000000000010",
                 "region":{"type":"Point","coordinates":[121.5,31.2]},
                 "radius":2.5}
                """;
        Fence fence = mapper.readValue(pointFence, Fence.class);
        assertThat(fence.region()).isInstanceOf(FenceRegion.PointRegion.class);

        JsonNode back = mapper.readTree(mapper.writeValueAsString(fence));
        assertThat(back.get("region").get("type").asText()).isEqualTo("Point");
        assertThat(back.get("region").get("coordinates").isArray()).isTrue();

        String polygonFence = """
                {"id":"00000000-0000-0000-0000-000000000011",
                 "region":{"type":"Polygon","coordinates":[[[0,0],[1,0],[1,1],[0,0]]]}}
                """;
        Fence polygon = mapper.readValue(polygonFence, Fence.class);
        assertThat(polygon.region()).isInstanceOf(FenceRegion.PolygonRegion.class);
    }

    @Test
    void unknownFieldsAreIgnoredForForwardCompatibility() throws Exception {
        Location location = mapper.readValue("""
                {"position":{"type":"Point","coordinates":[1,2]},
                 "source":"s","provider_type":"uwb","provider_id":"p",
                 "brand_new_field":"ignore me"}
                """, Location.class);
        assertThat(location.providerId()).isEqualTo("p");
    }
}
