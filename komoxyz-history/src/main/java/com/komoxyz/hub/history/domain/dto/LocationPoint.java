package com.komoxyz.hub.history.domain.dto;

import java.util.Locale;

/**
 * 二维坐标点（WGS84）。
 *
 * <p>存在的理由只有一个：拼 PostGIS 的 WKT。{@code ST_GeomFromText} 需要
 * {@code "lon lat"} 文本，而 {@code double} 的默认 {@code toString} 在部分 JVM/locale
 * 下会输出逗号小数点 —— 那个 WKT 直接语法错误。这里统一 {@link Locale#ROOT} 格式化。
 *
 * <p>只保留二维：围栏包含判定用 2D 几何（{@code ST_Contains} 对 PointZ 需要
 * {@code ST_Force2D}），高程由 extrusion/floor 另行表达。
 */
public record LocationPoint(double lon, double lat) {

    /** WKT 顶点片段；9 位小数约为 0.1mm，足够表达任何现场标定。 */
    public String wkt() {
        return String.format(Locale.ROOT, "%.9f %.9f", lon, lat);
    }
}
