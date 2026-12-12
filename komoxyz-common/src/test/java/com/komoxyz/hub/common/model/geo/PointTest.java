package com.komoxyz.hub.common.model.geo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PointTest {

    @Test
    void twoAndThreeDimensionalPoints() {
        Point two = Point.of(1.5, 2.5);
        assertThat(two.hasZ()).isFalse();
        assertThat(two.z()).isZero();

        Point three = Point.of(1.5, 2.5, 9.0);
        assertThat(three.hasZ()).isTrue();
        assertThat(three.z()).isEqualTo(9.0);
    }

    @Test
    void typeIsFilledWhenMissingAndValidatedWhenPresent() {
        assertThat(new Point(null, new double[]{1, 2}).type()).isEqualTo("Point");
        assertThatThrownBy(() -> new Point("LineString", new double[]{1, 2}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void illegalCoordinateLengthIsRejected() {
        assertThatThrownBy(() -> new Point("Point", new double[]{1}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Point("Point", new double[]{1, 2, 3, 4}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Point("Point", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void polygonRequiresClosedRing() {
        assertThatThrownBy(() -> new Polygon("Polygon", new double[][][]{{{0, 0}, {1, 0}, {1, 1}}}))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
