package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.enums.TransformationType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.testsupport.TestZones;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 四种变换的合法/非法组合，以及 transformation_type 缺省时的推断。
 */
class ZoneTransformationFactoryTest {

    private static final List<double[]> GCP = List.of(new double[]{121.0, 31.0, 0.0, 0.0});

    @Test
    void gcpRequiresControlPointsOrAnchors() {
        Zone valid = TestZones.zone(TransformationType.GCP, GCP, null, null);
        assertThat(ZoneTransformationFactory.of(valid)).isInstanceOf(ZoneTransformation.Gcp.class);

        Zone invalid = TestZones.zone(TransformationType.GCP, null, null, null);
        assertThatThrownBy(() -> ZoneTransformationFactory.of(invalid))
                .isInstanceOf(HubException.class)
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(422));
    }

    @Test
    void benchmarkRequiresSurfaceProjection() {
        Zone valid = TestZones.benchmark("EPSG:32632", new double[]{500000, 3435000}, 0, 0, 1);
        assertThat(ZoneTransformationFactory.of(valid)).isInstanceOf(ZoneTransformation.Benchmark.class);

        Zone invalid = TestZones.benchmark(null, new double[]{0, 0}, 0, 0, 1);
        assertThatThrownBy(() -> ZoneTransformationFactory.of(invalid))
                .isInstanceOf(HubException.class);
    }

    @Test
    void benchmarkScaleFactorMustBePositive() {
        Zone invalid = TestZones.benchmark("EPSG:32632", new double[]{0, 0}, 0, 0, 0);
        assertThatThrownBy(() -> ZoneTransformationFactory.of(invalid))
                .isInstanceOf(HubException.class);
    }

    @Test
    void proximityMustNotCarryGroundControlPoints() {
        Zone valid = TestZones.zone(TransformationType.PROXIMITY, null, Point.of(121, 31), 10.0);
        assertThat(ZoneTransformationFactory.of(valid)).isInstanceOf(ZoneTransformation.Proximity.class);

        Zone invalid = TestZones.zone(TransformationType.PROXIMITY, GCP, Point.of(121, 31), 10.0);
        assertThatThrownBy(() -> ZoneTransformationFactory.of(invalid))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("MUST NOT");
    }

    @Test
    void proximityRequiresPositionAndRadius() {
        Zone noRadius = TestZones.zone(TransformationType.PROXIMITY, null, Point.of(121, 31), null);
        assertThatThrownBy(() -> ZoneTransformationFactory.of(noRadius)).isInstanceOf(HubException.class);

        Zone noPosition = TestZones.zone(TransformationType.PROXIMITY, null, null, 10.0);
        assertThatThrownBy(() -> ZoneTransformationFactory.of(noPosition)).isInstanceOf(HubException.class);
    }

    @Test
    void noneNeedsNothing() {
        Zone zone = TestZones.zone(TransformationType.NONE, null, null, null);
        assertThat(ZoneTransformationFactory.of(zone)).isInstanceOf(ZoneTransformation.None.class);
    }

    @Test
    void missingTransformationTypeIsInferredFromData() {
        assertThat(ZoneTransformationFactory.of(TestZones.zone(null, GCP, null, null)))
                .isInstanceOf(ZoneTransformation.Gcp.class);
        assertThat(ZoneTransformationFactory.of(TestZones.zone(null, null, Point.of(1, 2), 5.0)))
                .isInstanceOf(ZoneTransformation.Proximity.class);
        assertThat(ZoneTransformationFactory.of(TestZones.zone(null, null, null, null)))
                .isInstanceOf(ZoneTransformation.None.class);
    }

    @Test
    void nullZoneIsRejected() {
        assertThatThrownBy(() -> ZoneTransformationFactory.of(null)).isInstanceOf(HubException.class);
    }
}
