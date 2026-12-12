package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.crs.CrsException;
import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;
import org.locationtech.proj4j.CoordinateTransform;
import org.locationtech.proj4j.CoordinateTransformFactory;
import org.locationtech.proj4j.ProjCoordinate;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * proj4j 的薄封装：单例 {@link CRSFactory} + 按 {@code from→to} 缓存 {@link CoordinateTransform}。
 *
 * <p>为什么必须缓存：{@code CRSFactory.createFromName} 会查 EPSG 注册表并解析 WKT，
 * 每条位置上报都新建一次会让 ingest 的 CPU 全耗在这上面。
 *
 * <p>坐标轴约定：proj4j 的 {@code x} 是经度/easting、{@code y} 是纬度/northing，
 * 与 GeoJSON 一致。遇到 {@code axis=neu} 的 EPSG 需要手工交换，当前白名单里的几个都不涉及。
 */
public final class ProjectionSupport {

    private static final String WGS84 = "EPSG:4326";
    private static final CRSFactory CRS_FACTORY = new CRSFactory();
    private static final CoordinateTransformFactory TRANSFORM_FACTORY = new CoordinateTransformFactory();

    private final Map<String, CoordinateTransform> cache = new ConcurrentHashMap<>();

    /** WGS84 → 目标投影，返回 {@code [x, y]}。 */
    public double[] projectFromWgs84(double lon, double lat, String targetCrs) {
        return transform(WGS84, normalize(targetCrs), lon, lat);
    }

    /** 源投影 → WGS84，返回 {@code [lon, lat]}。 */
    public double[] unprojectToWgs84(double x, double y, String sourceCrs) {
        return transform(normalize(sourceCrs), WGS84, x, y);
    }

    private double[] transform(String from, String to, double x, double y) {
        if (from.equals(to)) {
            return new double[]{x, y};
        }
        CoordinateTransform transform = cache.computeIfAbsent(from + "->" + to, key -> {
            try {
                CoordinateReferenceSystem source = CRS_FACTORY.createFromName(from);
                CoordinateReferenceSystem target = CRS_FACTORY.createFromName(to);
                return TRANSFORM_FACTORY.createTransform(source, target);
            } catch (RuntimeException e) {
                throw CrsException.unsupported(from + " -> " + to);
            }
        });
        ProjCoordinate out = new ProjCoordinate();
        transform.transform(new ProjCoordinate(x, y), out);
        if (!Double.isFinite(out.x) || !Double.isFinite(out.y)) {
            throw CrsException.unprocessable("projection produced a non-finite coordinate (" + from + " -> " + to + ")");
        }
        return new double[]{out.x, out.y};
    }

    private static String normalize(String crs) {
        if (crs == null || crs.isBlank()) {
            return WGS84;
        }
        return crs.trim().toUpperCase(Locale.ROOT);
    }
}
