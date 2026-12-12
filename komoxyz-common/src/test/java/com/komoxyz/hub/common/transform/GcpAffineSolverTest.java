package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.error.HubException;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 仿射求解的数值断言。
 *
 * <p>重点：3 点必须精确、≥4 点最小二乘、共线必须 422、
 * 纬度 60° 时必须做 cos 缩放（否则东西向误差可达 100%）。
 */
class GcpAffineSolverTest {

    /** 真值变换：lat 31°，lon/lat 与 local 米制坐标的线性关系。 */
    private static double[] truePoint(double lat0, double lx, double ly) {
        double lon = 121.0 + 9.0e-6 * lx + 1.0e-6 * ly;
        double lat = lat0 + 1.0e-6 * lx + 9.0e-6 * ly;
        return new double[]{lon, lat, lx, ly};
    }

    @Test
    void threePointsGiveExactAffine() {
        List<double[]> cps = List.of(
                truePoint(31.0, 0, 0),
                truePoint(31.0, 100, 0),
                truePoint(31.0, 0, 100));

        AffineTransform2D affine = GcpAffineSolver.solve(cps);

        assertThat(affine.controlPointCount()).isEqualTo(3);
        assertThat(affine.residualRms()).isLessThan(1e-6);

        double[] lonLat = affine.localToWgs84(37, -12);
        double[] xy = affine.wgs84ToLocal(lonLat[0], lonLat[1]);
        assertThat(xy[0]).isCloseTo(37, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(xy[1]).isCloseTo(-12, org.assertj.core.data.Offset.offset(1e-6));

        // 与真值直接比较（1e-9 度 ≈ 0.1 mm）
        double[] truth = truePoint(31.0, 37, -12);
        assertThat(lonLat[0]).isCloseTo(truth[0], org.assertj.core.data.Offset.offset(1e-9));
        assertThat(lonLat[1]).isCloseTo(truth[1], org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void fourPlusPointsUseLeastSquaresAndReportResidual() {
        List<double[]> exact = new ArrayList<>(List.of(
                truePoint(31.0, 0, 0),
                truePoint(31.0, 100, 0),
                truePoint(31.0, 0, 100),
                truePoint(31.0, 100, 100),
                truePoint(31.0, 50, 20),
                truePoint(31.0, -30, 70)));
        // 加 ±0.3 m 量级的噪声（1e-6 度 ≈ 0.11 m）
        List<double[]> noisy = new ArrayList<>();
        for (int i = 0; i < exact.size(); i++) {
            double[] cp = exact.get(i).clone();
            cp[0] += (i % 2 == 0 ? 1 : -1) * 1e-6;
            cp[1] += (i % 3 == 0 ? -1 : 1) * 0.5e-6;
            noisy.add(cp);
        }

        AffineTransform2D affine = GcpAffineSolver.solve(noisy);

        assertThat(affine.controlPointCount()).isEqualTo(6);
        assertThat(affine.residualRms()).isLessThan(1.0);

        // 对无噪声真值点的预测误差应在亚米级
        double[] lonLat = affine.localToWgs84(80, 40);
        double[] truth = truePoint(31.0, 80, 40);
        assertThat(lonLat[0]).isCloseTo(truth[0], org.assertj.core.data.Offset.offset(1e-5));
        assertThat(lonLat[1]).isCloseTo(truth[1], org.assertj.core.data.Offset.offset(1e-5));
    }

    @Test
    void collinearPointsAreRejected() {
        List<double[]> cps = List.of(
                truePoint(31.0, 0, 0),
                truePoint(31.0, 10, 10),
                truePoint(31.0, 20, 20));
        assertThatThrownBy(() -> GcpAffineSolver.solve(cps))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("degenerate")
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(422));
    }

    @Test
    void fewerThanThreePointsAreRejected() {
        assertThatThrownBy(() -> GcpAffineSolver.solve(List.of(truePoint(31, 0, 0), truePoint(31, 1, 0))))
                .isInstanceOf(HubException.class);
    }

    @Test
    void latitudeScalingKeepsAccuracyAtSixtyDegrees() {
        // 纬度 60°：cos(60°)=0.5，不做缩放的实现会把东西向误差放大一倍
        List<double[]> cps = List.of(
                truePoint(60.0, 0, 0),
                truePoint(60.0, 200, 0),
                truePoint(60.0, 0, 200));

        AffineTransform2D affine = GcpAffineSolver.solve(cps);
        double[] lonLat = affine.localToWgs84(150, 130);
        double[] truth = truePoint(60.0, 150, 130);

        assertThat(lonLat[0]).isCloseTo(truth[0], org.assertj.core.data.Offset.offset(1e-9));
        assertThat(lonLat[1]).isCloseTo(truth[1], org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void nonFiniteControlPointIsRejected() {
        List<double[]> cps = List.of(
                new double[]{121.0, 31.0, 0, 0},
                new double[]{121.001, 31.0, 100, 0},
                new double[]{Double.NaN, 31.001, 0, 100});
        assertThatThrownBy(() -> GcpAffineSolver.solve(cps)).isInstanceOf(HubException.class);
    }
}
