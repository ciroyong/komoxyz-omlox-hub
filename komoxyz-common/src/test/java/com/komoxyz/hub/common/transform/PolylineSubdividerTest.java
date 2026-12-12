package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.crs.CrsException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PolylineSubdividerTest {

    @Test
    void longSegmentIsSplitIntoSegmentsNoLongerThanTheLimit() {
        double[][] subdivided = PolylineSubdivider.subdivide(new double[][]{{0, 0}, {25, 0}}, 10);

        assertThat(subdivided.length).isEqualTo(4);
        assertThat(subdivided[0]).containsExactly(0, 0);
        assertThat(subdivided[3]).containsExactly(25, 0);
        for (int i = 1; i < subdivided.length; i++) {
            double length = Math.abs(subdivided[i][0] - subdivided[i - 1][0]);
            assertThat(length).isLessThanOrEqualTo(10d + 1e-9);
        }
        // 等分：25 / ceil(2.5) = 8.333…
        assertThat(subdivided[1][0]).isCloseTo(25d / 3, within(1e-12));
    }

    @Test
    void segmentsWithinTheLimitAreKeptAsIs() {
        double[][] vertices = {{0, 0}, {5, 0}, {5, 5}};

        assertThat(PolylineSubdivider.subdivide(vertices, 10)).isSameAs(vertices);
    }

    @Test
    void closedRingStaysClosedAndItsClosingVertexIsKept() {
        double[][] ring = {{0, 0}, {20, 0}, {20, 20}, {0, 0}};

        double[][] subdivided = PolylineSubdivider.subdivide(ring, 10);

        // 两段 20 m 各拆 2 段，斜边 28.28 m 拆 3 段：1 + 2 + 2 + 3 = 8
        assertThat(subdivided.length).isEqualTo(8);
        assertThat(subdivided[subdivided.length - 1]).containsExactly(0, 0);
        assertThat(subdivided[0]).containsExactly(0, 0);
    }

    @Test
    void duplicateVerticesAreKeptWithoutDividingByZero() {
        double[][] vertices = {{1, 1}, {1, 1}, {1, 2}};

        double[][] subdivided = PolylineSubdivider.subdivide(vertices, 10);

        assertThat(subdivided.length).isEqualTo(3);
        assertThat(subdivided[0]).containsExactly(1, 1);
    }

    @Test
    void thirdDimensionIsInterpolated() {
        double[][] subdivided = PolylineSubdivider.subdivide(new double[][]{{0, 0, 0}, {20, 0, 10}}, 10);

        assertThat(subdivided.length).isEqualTo(3);
        assertThat(subdivided[1]).hasSize(3);
        assertThat(subdivided[1][2]).isCloseTo(5.0, within(1e-12));
    }

    @Test
    void mixedDimensionsFallBackToTwoDimensions() {
        double[][] subdivided = PolylineSubdivider.subdivide(new double[][]{{0, 0, 3}, {20, 0}}, 10);

        assertThat(subdivided[1]).hasSize(2);
    }

    @Test
    void nonPositiveLimitIsUnprocessable() {
        assertThatThrownBy(() -> PolylineSubdivider.subdivide(new double[][]{{0, 0}, {1, 1}}, 0))
                .isInstanceOf(CrsException.class)
                .hasMessageContaining("max segment");
    }

    @Test
    void nullAndSingletonInputAreReturnedUnchanged() {
        assertThat(PolylineSubdivider.subdivide(null, 10)).isEmpty();

        double[][] singleton = {{1, 2}};
        assertThat(PolylineSubdivider.subdivide(singleton, 10)).isSameAs(singleton);
    }
}
