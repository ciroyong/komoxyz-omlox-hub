package com.komoxyz.hub.common.model.geo;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.io.IOException;

/**
 * {@code Fence.region} 的建模：规范声明为 {@code oneOf(Point, Polygon)}。
 *
 * <p>用 sealed 而不是 {@code JsonNode}：围栏判定要区分"圆（Point+radius）"与"多边形"，
 * 让类型系统承载这个差异，后续 {@code switch} 才能穷尽。
 *
 * <p>线格式仍是裸的 GeoJSON 对象（不包一层 {@code {"point": ...}}），
 * {@link #geometry()} 直接返回原始 {@code Point} / {@code Polygon}。
 */
@JsonDeserialize(using = FenceRegion.Deserializer.class)
public sealed interface FenceRegion {

    record PointRegion(Point point) implements FenceRegion {
        @JsonValue
        public Point geometry() {
            return point;
        }
    }

    record PolygonRegion(Polygon polygon) implements FenceRegion {
        @JsonValue
        public Polygon geometry() {
            return polygon;
        }
    }

    /** 精确形状；用于三维判定与空间索引。 */
    Object geometry();

    /**
     * 按 GeoJSON {@code type} 分派。因为 {@code Point} / {@code Polygon} 都带 {@code type}
     * 且形状不同，这里用 {@code type} 判定，而不是"字段探测"。
     */
    final class Deserializer extends JsonDeserializer<FenceRegion> {
        @Override
        public FenceRegion deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
            JsonNode node = p.getCodec().readTree(p);
            if (node == null || node.isNull()) {
                return null;
            }
            String type = node.path("type").asText("");
            return switch (type) {
                case Point.TYPE -> new PointRegion(p.getCodec().treeToValue(node, Point.class));
                case Polygon.TYPE -> new PolygonRegion(p.getCodec().treeToValue(node, Polygon.class));
                default -> throw new IllegalArgumentException(
                        "Fence.region must be a GeoJSON Point or Polygon, got type: " + type);
            };
        }
    }
}
