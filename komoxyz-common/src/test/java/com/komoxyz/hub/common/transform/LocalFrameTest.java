package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.crs.CrsException;
import com.komoxyz.hub.common.model.geo.Point;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class LocalFrameTest {

    private static final Point SHANGHAI = Point.of(121.5, 31.2);

    @Test
    void originMapsToTheGlobalReference() {
        LocalFrame frame = LocalFrame.of(SHANGHAI, null, null, null);

        Point wgs84 = frame.toWgs84(0, 0);

        assertThat(wgs84.x()).isEqualTo(SHANGHAI.x());
        assertThat(wgs84.y()).isEqualTo(SHANGHAI.y());
    }

    @Test
    void localReferenceIsThePointThatMapsToTheGlobalReference() {
        Point localReference = Point.of(10, 20);
        LocalFrame frame = LocalFrame.of(SHANGHAI, localReference, null, null);

        assertThat(frame.toWgs84(10, 20).x()).isEqualTo(SHANGHAI.x());
        assertThat(frame.toWgs84(10, 20).y()).isEqualTo(SHANGHAI.y());

        // 从参考点再向北 100 m
        Point north = frame.toWgs84(10, 120);
        assertThat(north.y()).isCloseTo(SHANGHAI.y() + 100d / 111_320d, within(1e-12));
        assertThat(north.x()).isCloseTo(SHANGHAI.x(), within(1e-12));
    }

    @Test
    void longitudeIsScaledByCosineOfLatitude() {
        Point at60 = Point.of(10.0, 60.0);
        LocalFrame frame = LocalFrame.of(at60, null, null, null);
        double oneDegreeOfLongitude = 111_320d * Math.cos(Math.toRadians(60.0));

        Point east = frame.toWgs84(oneDegreeOfLongitude, 0);

        assertThat(east.x()).isCloseTo(11.0, within(1e-12));
        assertThat(east.y()).isCloseTo(60.0, within(1e-12));
    }

    @Test
    void rotationOfNinetyDegreesPointsPlusXToNorth() {
        LocalFrame frame = LocalFrame.of(SHANGHAI, null, 90.0, null);

        Point rotated = frame.toWgs84(100, 0);

        assertThat(rotated.y()).isCloseTo(SHANGHAI.y() + 100d / 111_320d, within(1e-12));
        assertThat(rotated.x()).isCloseTo(SHANGHAI.x(), within(1e-12));
    }

    @Test
    void meridianConvergenceAddsToRotation() {
        Point viaRotation = LocalFrame.of(SHANGHAI, null, 90.0, null).toWgs84(50, -30);
        Point viaBoth = LocalFrame.of(SHANGHAI, null, 45.0, 45.0).toWgs84(50, -30);

        assertThat(viaBoth.x()).isCloseTo(viaRotation.x(), within(1e-12));
        assertThat(viaBoth.y()).isCloseTo(viaRotation.y(), within(1e-12));
    }

    @Test
    void thirdDimensionIsPreservedOnlyWhenProvided() {
        LocalFrame frame = LocalFrame.of(SHANGHAI, null, null, null);

        Point withZ = frame.toWgs84(1, 2, 3.5);
        Point withoutZ = frame.toWgs84(1, 2, null);

        assertThat(withZ.hasZ()).isTrue();
        assertThat(withZ.z()).isEqualTo(3.5);
        assertThat(withoutZ.hasZ()).isFalse();
    }

    @Test
    void nullRotationAndConvergenceDefaultToZero() {
        LocalFrame explicit = LocalFrame.of(SHANGHAI, null, 0.0, 0.0);
        LocalFrame implicit = LocalFrame.of(SHANGHAI, null, null, null);

        Point a = explicit.toWgs84(12.5, -7.5);
        Point b = implicit.toWgs84(12.5, -7.5);

        assertThat(a.x()).isEqualTo(b.x());
        assertThat(a.y()).isEqualTo(b.y());
    }

    @Test
    void missingGlobalReferenceIsUnprocessable() {
        assertThatThrownBy(() -> LocalFrame.of(null, null, null, null))
                .isInstanceOf(CrsException.class)
                .hasMessageContaining("global_reference");
    }

    @Test
    void referenceAtThePoleIsRejected() {
        assertThatThrownBy(() -> LocalFrame.of(Point.of(0, 90), null, null, null))
                .isInstanceOf(CrsException.class)
                .hasMessageContaining("pole");
    }
}
