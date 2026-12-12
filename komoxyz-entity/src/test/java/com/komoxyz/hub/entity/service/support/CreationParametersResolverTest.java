package com.komoxyz.hub.entity.service.support;

import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.enums.TransformationType;
import com.komoxyz.hub.common.enums.ZoneType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.creation.CreationParameters;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.LineString;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.geo.Polygon;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class CreationParametersResolverTest {

    private static final UUID ZONE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final Point GLOBAL_REFERENCE = Point.of(121.5, 31.2);

    private final StubCrsService crs = new StubCrsService();
    private final Zone zone = zone(ZONE_ID, Point.of(121.0, 31.0));
    private final CreationParametersResolver resolver =
            new CreationParametersResolver(crs, id -> {
                if (!id.equals(ZONE_ID)) {
                    throw HubException.notFound("zone " + id + " does not exist");
                }
                return zone;
            });

    @Test
    void zoneWithoutGlobalReferenceIsUnprocessable() {
        CreationParameters params = params(null, null, lineString(new double[][]{{0, 0}, {10, 0}}));

        assertThatThrownBy(() -> resolver.zone(params, false))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("global_reference");
    }

    @Test
    void zoneWithoutLocalCoordinatesIsUnprocessable() {
        CreationParameters params = params(GLOBAL_REFERENCE, null, null);

        assertThatThrownBy(() -> resolver.zone(params, false))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("local_coordinates");
    }

    @Test
    void zoneProducesGcpZoneWithMappedVertices() {
        CreationParameters params = params(GLOBAL_REFERENCE, null,
                lineString(new double[][]{{0, 0}, {100, 0}, {100, 50}}));

        Zone zone = resolver.zone(params, false);

        assertThat(zone.type()).isEqualTo(ZoneType.UNKNOWN);
        assertThat(zone.transformationType()).isEqualTo(TransformationType.GCP);
        assertThat(zone.needTransformation()).isTrue();
        assertThat(zone.groundControlPoints()).hasSize(3);
        assertThat(zone.groundControlPoints().get(0)).containsExactly(121.5, 31.2, 0, 0);

        double expectedLon = 121.5 + 100d / 111_320d / Math.cos(Math.toRadians(31.2));
        assertThat(zone.groundControlPoints().get(1)[0]).isCloseTo(expectedLon, within(1e-12));
        assertThat(zone.groundControlPoints().get(1)[1]).isCloseTo(31.2, within(1e-12));

        // position 是三点质心；radius 未给时取到 local_reference 的最远距离
        assertThat(zone.position().y()).isCloseTo(31.2 + (50d / 3) / 111_320d, within(1e-12));
        assertThat(zone.radius()).isCloseTo(Math.hypot(100, 50), within(1e-9));
        assertThat(zone.incompleteConfiguration()).isFalse();
    }

    @Test
    void zoneIsMarkedIncompleteWithFewerThanThreeControlPoints() {
        CreationParameters params = params(GLOBAL_REFERENCE, null, lineString(new double[][]{{0, 0}, {10, 0}}));

        assertThat(resolver.zone(params, false).incompleteConfiguration()).isTrue();
    }

    @Test
    void subdivideAddsIntermediateControlPoints() {
        CreationParameters params = params(GLOBAL_REFERENCE, null, lineString(new double[][]{{0, 0}, {25, 0}}));

        assertThat(resolver.zone(params, false).groundControlPoints()).hasSize(2);
        assertThat(resolver.zone(params, true).groundControlPoints()).hasSize(4);
    }

    @Test
    void fenceWithClosedPolygonKeepsRingClosed() {
        CreationParameters params = params(GLOBAL_REFERENCE, null,
                lineString(new double[][]{{0, 0}, {100, 0}, {100, 50}, {0, 0}}));

        Fence fence = resolver.fence(params, false);

        assertThat(fence.crs()).isEqualTo("EPSG:4326");
        assertThat(fence.zoneId()).isNull();
        FenceRegion.PolygonRegion region = (FenceRegion.PolygonRegion) fence.region();
        assertThat(region.polygon().coordinates()[0].length).isEqualTo(4);
        assertThat(region.polygon().coordinates()[0][3]).containsExactly(121.5, 31.2);
    }

    @Test
    void fenceWithOpenTriangleClosesTheRing() {
        CreationParameters params = params(GLOBAL_REFERENCE, null,
                lineString(new double[][]{{0, 0}, {100, 0}, {100, 50}}));

        Fence fence = resolver.fence(params, false);

        Polygon polygon = ((FenceRegion.PolygonRegion) fence.region()).polygon();
        assertThat(polygon.coordinates()[0].length).isEqualTo(4);
        assertThat(polygon.coordinates()[0][3]).isEqualTo(polygon.coordinates()[0][0]);
    }

    @Test
    void fenceWithTwoVerticesAndRadiusBecomesACircleAtTheMidpoint() {
        CreationParameters params = withRadius(
                params(GLOBAL_REFERENCE, null, lineString(new double[][]{{0, 0}, {100, 0}})), 5.0);

        Fence fence = resolver.fence(params, false);

        FenceRegion.PointRegion region = (FenceRegion.PointRegion) fence.region();
        double midLon = 121.5 + 50d / 111_320d / Math.cos(Math.toRadians(31.2));
        assertThat(region.point().x()).isCloseTo(midLon, within(1e-12));
        assertThat(region.point().y()).isCloseTo(31.2, within(1e-12));
        assertThat(fence.radius()).isEqualTo(5.0);
    }

    @Test
    void fenceWithTwoVerticesWithoutRadiusIsUnprocessable() {
        CreationParameters params = params(GLOBAL_REFERENCE, null, lineString(new double[][]{{0, 0}, {100, 0}}));

        assertThatThrownBy(() -> resolver.fence(params, false))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("at least 3");
    }

    @Test
    void fenceWithoutAnyReferenceIsUnprocessable() {
        CreationParameters params = params(null, null, lineString(new double[][]{{0, 0}, {1, 0}, {1, 1}}));

        assertThatThrownBy(() -> resolver.fence(params, false))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("global_reference");
    }

    @Test
    void fenceWithZoneIdDelegatesToCrsServiceAndKeepsZoneId() {
        CreationParameters params = withZoneId(
                params(null, null, lineString(new double[][]{{0, 0}, {100, 0}, {100, 50}})), ZONE_ID);

        Fence fence = resolver.fence(params, false);

        assertThat(crs.calls).isEqualTo(3);
        assertThat(crs.lastZone).isSameAs(zone);
        assertThat(fence.zoneId()).isEqualTo(ZONE_ID);
    }

    @Test
    void fenceFromLocalReferenceRadiusAndZoneBecomesACircle() {
        CreationParameters params = withZoneId(
                withRadius(params(null, Point.of(10, 20), null), 3.0), ZONE_ID);

        Fence fence = resolver.fence(params, false);

        FenceRegion.PointRegion region = (FenceRegion.PointRegion) fence.region();
        assertThat(region.point().x()).isCloseTo(121.0 + 10 / 100_000d, within(1e-12));
        assertThat(region.point().y()).isCloseTo(31.0 + 20 / 100_000d, within(1e-12));
        assertThat(fence.radius()).isEqualTo(3.0);
    }

    @Test
    void fenceWithoutGeometryOrZoneIsUnprocessable() {
        CreationParameters params = params(null, null, null);

        assertThatThrownBy(() -> resolver.fence(params, false))
                .isInstanceOf(HubException.class);
    }

    @Test
    void unknownZonePropagatesNotFound() {
        CreationParameters params = withZoneId(
                params(null, null, lineString(new double[][]{{0, 0}, {1, 0}, {1, 1}})),
                UUID.fromString("00000000-0000-0000-0000-0000000000ff"));

        assertThatThrownBy(() -> resolver.fence(params, false))
                .isInstanceOf(HubException.class)
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(404));
    }

    @Test
    void sparseZoneReferenceLeavesRadiusNullInsteadOfZero() {
        CreationParameters params = params(GLOBAL_REFERENCE, null,
                lineString(new double[][]{{0, 0}, {0, 0}, {0, 0}}));

        assertThat(resolver.zone(params, false).radius()).isNull();
    }

    private static CreationParameters params(Point globalReference, Point localReference, LineString coordinates) {
        return new CreationParameters(globalReference, coordinates, null, localReference, null, null, null, null);
    }

    private static CreationParameters withRadius(CreationParameters params, Double radius) {
        return new CreationParameters(params.globalReference(), params.localCoordinates(), params.creationType(),
                params.localReference(), params.rotation(), params.meridianConvergence(), radius, params.zoneId());
    }

    private static CreationParameters withZoneId(CreationParameters params, UUID zoneId) {
        return new CreationParameters(params.globalReference(), params.localCoordinates(), params.creationType(),
                params.localReference(), params.rotation(), params.meridianConvergence(), params.radius(), zoneId);
    }

    private static LineString lineString(double[][] coordinates) {
        return new LineString(LineString.TYPE, coordinates);
    }

    private static Zone zone(UUID id, Point position) {
        return new Zone(id, null, position, 100.0, null, null, null,
                ZoneType.UWB, TransformationType.BENCHMARK,
                null, null, null, true, null, null, null, null,
                null, 0.0, 0.0, 1.0, Point.of(0, 0), "EPSG:32632", null,
                List.of(), null, null);
    }

    /**
     * local (x, y) → (121 + x/1e5, 31 + y/1e5)：数值便于手算断言，
     * 同时记录调用次数与传入的 zone（验证走的是 CrsService 而不是切平面近似）。
     */
    private static final class StubCrsService implements CrsService {

        private int calls;
        private Zone lastZone;

        @Override
        public Point toWgs84(Point source, String sourceCrs, Zone zone, boolean needTransformation) {
            calls++;
            lastZone = zone;
            return Point.of(121.0 + source.x() / 100_000d, 31.0 + source.y() / 100_000d);
        }

        @Override
        public Point toLocal(Point wgs84, Zone zone) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public Point project(Point wgs84, String targetCrs) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public boolean isSupported(String crs) {
            return true;
        }
    }
}
