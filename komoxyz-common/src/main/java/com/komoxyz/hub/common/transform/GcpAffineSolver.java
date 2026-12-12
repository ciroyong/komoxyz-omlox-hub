package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.error.HubException;

import java.util.List;

/**
 * 用地面控制点求解 local → WGS84 仿射变换。
 *
 * <p>数学：{@code lon = lonRef + (a·lx + b·ly + c) / cos(latRef)}，
 * {@code lat = latRef + (d·lx + e·ly + f)}。两组独立的三元线性方程。
 * <ul>
 *   <li>N == 3：精确解（唯一确定仿射）</li>
 *   <li>N &gt; 3：最小二乘（正规方程 {@code (AᵀA)θ = Aᵀb}）</li>
 *   <li>N &lt; 3：无法确定仿射，抛 422</li>
 * </ul>
 *
 * <p>不引入 commons-math：只有 3×3 正规方程，带主元的高斯消元足够，
 * 引重依赖会让 Alpine 镜像体积与启动成本都上去。
 */
public final class GcpAffineSolver {

    private static final double DEGENERATE_RATIO = 1e-12;

    private GcpAffineSolver() {
    }

    /**
     * @param controlPoints 每项 {@code [lon, lat, localX, localY]}，与规范 GCP 的元素顺序一致
     */
    public static AffineTransform2D solve(List<double[]> controlPoints) {
        if (controlPoints == null || controlPoints.size() < 3) {
            throw HubException.unprocessable(
                    "at least 3 ground control points are required to solve an affine transformation");
        }
        int n = controlPoints.size();
        for (double[] cp : controlPoints) {
            if (cp == null || cp.length < 4) {
                throw HubException.unprocessable("ground control point must be [lon, lat, localX, localY]");
            }
            for (int i = 0; i < 4; i++) {
                if (!Double.isFinite(cp[i])) {
                    throw HubException.unprocessable("ground control point contains a non-finite value");
                }
            }
        }

        double lonRef = 0;
        double latRef = 0;
        for (double[] cp : controlPoints) {
            lonRef += cp[0];
            latRef += cp[1];
        }
        lonRef /= n;
        latRef /= n;
        double lonScale = Math.cos(Math.toRadians(latRef));
        if (lonScale <= 1e-9) {
            // 极点附近的经度退化，仿射没有意义
            throw HubException.unprocessable("degenerate control points: latitude too close to a pole");
        }

        // 正规方程的三个统计量：Σx、Σy、Σ1、Σxx、Σxy、Σyy……
        double sxx = 0;
        double sxy = 0;
        double syy = 0;
        double sx = 0;
        double sy = 0;
        double sbx = 0;
        double sby = 0;
        double sbxx = 0;
        double sbxy = 0;
        double sbyx = 0;
        double sbyy = 0;
        for (double[] cp : controlPoints) {
            double lx = cp[2];
            double ly = cp[3];
            double bx = (cp[0] - lonRef) * lonScale;
            double by = cp[1] - latRef;
            sxx += lx * lx;
            sxy += lx * ly;
            syy += ly * ly;
            sx += lx;
            sy += ly;
            sbx += bx;
            sby += by;
            sbxx += bx * lx;
            sbxy += bx * ly;
            sbyx += by * lx;
            sbyy += by * ly;
        }

        double[][] atA = {
                {sxx, sxy, sx},
                {sxy, syy, sy},
                {sx, sy, n}
        };
        double[] atBx = {sbxx, sbxy, sbx};
        double[] atBy = {sbyx, sbyy, sby};

        double det = determinant3(atA);
        double norm = frobenius3(atA);
        if (norm == 0 || Math.abs(det) <= DEGENERATE_RATIO * norm * norm * norm) {
            throw HubException.unprocessable(
                    "degenerate control points: local coordinates are collinear or coincident");
        }

        double[] lonCoefficients = solve3(atA, atBx);
        double[] latCoefficients = solve3(atA, atBy);

        AffineTransform2D transform = new AffineTransform2D(
                lonCoefficients[0], lonCoefficients[1], lonCoefficients[2],
                latCoefficients[0], latCoefficients[1], latCoefficients[2],
                lonRef, latRef, lonScale, 0d, n);

        double sumSquares = 0;
        for (double[] cp : controlPoints) {
            double r = transform.residualMeters(cp[0], cp[1], cp[2], cp[3]);
            sumSquares += r * r;
        }
        double rms = Math.sqrt(sumSquares / n);
        return new AffineTransform2D(
                transform.a(), transform.b(), transform.c(),
                transform.d(), transform.e(), transform.f(),
                lonRef, latRef, lonScale, rms, n);
    }

    /** 3×3 行列式（按第一行展开）。 */
    private static double determinant3(double[][] m) {
        return m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1])
                - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
                + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]);
    }

    private static double frobenius3(double[][] m) {
        double sum = 0;
        for (double[] row : m) {
            for (double v : row) {
                sum += v * v;
            }
        }
        return Math.sqrt(sum);
    }

    /** 带主元的高斯消元解 {@code A·x = b}。A 是 3×3，原地复制，不改入参。 */
    private static double[] solve3(double[][] a, double[] b) {
        double[][] m = new double[3][4];
        for (int i = 0; i < 3; i++) {
            System.arraycopy(a[i], 0, m[i], 0, 3);
            m[i][3] = b[i];
        }
        for (int col = 0; col < 3; col++) {
            int pivot = col;
            for (int row = col + 1; row < 3; row++) {
                if (Math.abs(m[row][col]) > Math.abs(m[pivot][col])) {
                    pivot = row;
                }
            }
            if (Math.abs(m[pivot][col]) < 1e-14) {
                throw HubException.unprocessable("degenerate control points: singular normal equations");
            }
            double[] tmp = m[col];
            m[col] = m[pivot];
            m[pivot] = tmp;
            for (int row = col + 1; row < 3; row++) {
                double factor = m[row][col] / m[col][col];
                for (int k = col; k < 4; k++) {
                    m[row][k] -= factor * m[col][k];
                }
            }
        }
        double[] x = new double[3];
        for (int row = 2; row >= 0; row--) {
            double sum = m[row][3];
            for (int k = row + 1; k < 3; k++) {
                sum -= m[row][k] * x[k];
            }
            x[row] = sum / m[row][row];
        }
        return x;
    }
}
