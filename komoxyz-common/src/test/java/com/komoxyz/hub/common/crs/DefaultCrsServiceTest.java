package com.komoxyz.hub.common.crs;

import com.komoxyz.hub.common.enums.TransformationType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Anchor;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.testsupport.TestZones;
import com.komoxyz.hub.common.transform.ProjectionSupport;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.data.Offset.offset;

class DefaultCrsServiceTest {

    private final DefaultCrsService service = new DefaultCrsService();

    /** 构造一个已知仿射的 gcp zone：lon = 121 + 9e-6·x + 1e-6·y，lat = 31 + 1e-6·x + 9e-6·y。 */
    private static Zone gcpZone(double lat0) {
        List<double[]> cps = new ArrayList<>();
        cps.add(new double[]{121.0, lat0, 0, 0});
        cps.add(new double[]{121.0 + 9e-6 * 100, lat0 + 1e-6 * 100, 100, 0});
        cps.add(new double[]{121.0 + 1e-6 * 100, lat0 + 9e-6 * 100, 0, 100});
        return TestZones.zone(TransformationType.GCP, cps, null, null);
    }

    @Test
    void missingCrsIsTreatedAsLocalAndTransformed() {
        Zone zone = gcpZone(31.0);
        Point local = Point.of(50, 50);

        Point wgs84 = service.toWgs84(local, null, zone);

        // 如果缺省被当成 EPSG:4326 直通，这里就会等于输入值（数值全错的经典事故）
        assertThat(wgs84.x()).isNotEqualTo(local.x());
        assertThat(wgs84.x()).isCloseTo(121.0 + 9e-6 * 50 + 1e-6 * 50, offset(1e-9));
        assertThat(wgs84.y()).isCloseTo(31.0 + 1e-6 * 50 + 9e-6 * 50, offset(1e-9));
    }

    @Test
    void localRoundTripStaysWithinOneMicrometre() {
        Zone zone = gcpZone(31.0);
        Point local = Point.of(37.5, -12.25);

        Point wgs84 = service.toWgs84(local, "local", zone);
        Point back = service.toLocal(wgs84, zone);

        assertThat(back.x()).isCloseTo(local.x(), offset(1e-6));
        assertThat(back.y()).isCloseTo(local.y(), offset(1e-6));
    }

    @Test
    void localWithoutZoneIsUnprocessableUnlessCallerOptsOut() {
        assertThatThrownBy(() -> service.toWgs84(Point.of(1, 2), "local", null))
                .isInstanceOf(HubException.class)
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(422));

        Point passthrough = service.toWgs84(Point.of(1, 2), "local", null, false);
        assertThat(passthrough.x()).isEqualTo(1);
        assertThat(passthrough.y()).isEqualTo(2);
    }

    @Test
    void epsg4326IsPassedThrough() {
        Point p = Point.of(121.5, 31.2);
        assertThat(service.toWgs84(p, "EPSG:4326", null)).isSameAs(p);
    }

    @Test
    void crsOutsideWhitelistIsBadRequest() {
        assertThatThrownBy(() -> service.toWgs84(Point.of(1, 2), "EPSG:9999", null))
                .isInstanceOf(HubException.class)
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(400));
        assertThatThrownBy(() -> service.project(Point.of(1, 2), "EPSG:9999"))
                .isInstanceOf(HubException.class);
    }

    @Test
    void mercatorProjectionRoundTrip() {
        Point wgs84 = Point.of(121.5, 31.2);
        Point projected = service.project(wgs84, "EPSG:3857");
        // 上海在 3857 下约为 1.35e7 / 3.65e6
        assertThat(projected.x()).isBetween(1.2e7, 1.5e7);
        assertThat(projected.y()).isBetween(3.0e6, 4.0e6);

        Point back = service.toWgs84(projected, "EPSG:3857", null);
        assertThat(back.x()).isCloseTo(wgs84.x(), offset(1e-6));
        assertThat(back.y()).isCloseTo(wgs84.y(), offset(1e-6));
    }

    @Test
    void benchmarkZoneRoundTrip() {
        ProjectionSupport projections = new ProjectionSupport();
        double[] origin = projections.projectFromWgs84(121.0, 31.0, "EPSG:32632");
        Zone zone = TestZones.benchmark("EPSG:32632", origin, 0, 0, 1.0);

        Point local = Point.of(123.4, -56.7);
        Point wgs84 = service.toWgs84(local, "local", zone);
        Point back = service.toLocal(wgs84, zone);

        assertThat(back.x()).isCloseTo(local.x(), offset(1e-6));
        assertThat(back.y()).isCloseTo(local.y(), offset(1e-6));
    }

    @Test
    void benchmarkWithRotationAndScaleRoundTrip() {
        ProjectionSupport projections = new ProjectionSupport();
        double[] origin = projections.projectFromWgs84(121.0, 31.0, "EPSG:32632");
        Zone zone = TestZones.benchmark("EPSG:32632", origin, 15.0, 2.0, 1.0004);

        Point local = Point.of(300.0, -120.0);
        Point wgs84 = service.toWgs84(local, "local", zone);
        Point back = service.toLocal(wgs84, zone);

        assertThat(back.x()).isCloseTo(local.x(), offset(1e-6));
        assertThat(back.y()).isCloseTo(local.y(), offset(1e-6));
    }

    @Test
    void proximityZoneReturnsZonePositionRegardlessOfInput() {
        Point center = Point.of(121.4, 31.1);
        Zone zone = TestZones.zone(TransformationType.PROXIMITY, null, center, 3.0);

        Point resolved = service.toWgs84(Point.of(0, 0), "local", zone);
        assertThat(resolved.x()).isEqualTo(center.x());
        assertThat(resolved.y()).isEqualTo(center.y());
    }

    @Test
    void controlPointsCanComeFromAnchorsWithCompleteCoordinates() {
        Point georef = Point.of(121.0 + 9e-6 * 100, 31.0 + 1e-6 * 100);
        List<Anchor> anchors = List.of(
                new Anchor("anchor-1", null, null, Point.of(0, 0), Point.of(121.0, 31.0),
                        null, null, null, null),
                new Anchor("anchor-2", null, null, Point.of(100, 0), georef,
                        null, null, null, null),
                // 缺 georeferenced_position：应被跳过而不是报错
                new Anchor("anchor-3", null, null, Point.of(0, 100), null,
                        null, null, null, null),
                new Anchor("anchor-4", null, null, Point.of(0, 100), Point.of(121.0 + 1e-6 * 100, 31.0 + 9e-6 * 100),
                        null, null, null, null));

        AnchorResolver resolver = id -> anchors.stream()
                .filter(a -> a.id().equals(id))
                .findFirst()
                .orElse(null);
        DefaultCrsService withAnchors = new DefaultCrsService(CrsWhitelist.defaults(), resolver);
        Zone zone = TestZones.zone(TransformationType.GCP, null, null, null);
        Zone withAnchorIds = new Zone(
                UUID.randomUUID(), null, null, null, null, null, null,
                zone.type(), TransformationType.GCP,
                null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null,
                List.of("anchor-1", "anchor-2", "anchor-3", "anchor-4"), null, null);

        Point wgs84 = withAnchors.toWgs84(Point.of(50, 50), "local", withAnchorIds);

        assertThat(wgs84.x()).isCloseTo(121.0 + 9e-6 * 50 + 1e-6 * 50, offset(1e-6));
        assertThat(wgs84.y()).isCloseTo(31.0 + 1e-6 * 50 + 9e-6 * 50, offset(1e-6));
    }
}
