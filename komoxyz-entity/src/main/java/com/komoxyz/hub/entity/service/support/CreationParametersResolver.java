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
import com.komoxyz.hub.common.transform.LocalFrame;
import com.komoxyz.hub.common.transform.PolylineSubdivider;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * {@code PUT /zones/fromlocal} 与 {@code PUT /fences/fromlocal} 的几何换算。
 *
 * <p><b>不落库、不广播</b>：规范对这两个操作的描述是 "Returns a minimal zone/fence based on
 * the creation parameters"，成功码 200 而非 201。客户端拿到结果后再走 {@code POST /zones}
 * 或 {@code POST /fences} 才是创建流程。
 *
 * <p>局部坐标的参照来源，二选一（同时给时以 {@code zone_id} 为准 —— 已标定的 zone 比
 * 单点锚定更可信）：
 * <ul>
 *   <li>{@code zone_id}：交给 {@link CrsService} 走该 zone 的四套变换之一（gcp/benchmark/
 *       proximity/none），与位置上报的换算完全同源</li>
 *   <li>{@code global_reference}：用 {@link LocalFrame} 做切平面近似（几公里内厘米级）</li>
 * </ul>
 *
 * <p>输出的几何坐标全部是 WGS84，因此返回的 fence {@code crs} 恒为 {@code EPSG:4326}；
 * 返回的 zone 把每个顶点写成 {@code ground_control_points} 的
 * {@code [lon, lat, localX, localY]}，拿到即可作为 gcp zone 创建。
 */
public final class CreationParametersResolver {

    /** {@code subdivide=true} 时的单段最大长度（米）。 */
    public static final double MAX_SEGMENT_METERS = 10d;

    private final CrsService crsService;
    private final ZoneLookup zoneLookup;

    public CreationParametersResolver(CrsService crsService, ZoneLookup zoneLookup) {
        this.crsService = Objects.requireNonNull(crsService, "crsService");
        this.zoneLookup = Objects.requireNonNull(zoneLookup, "zoneLookup");
    }

    /**
     * 把 local 折线/多边形顶点转成 WGS84，产出"最小 zone"。
     *
     * <p>规范要求 {@code local_coordinates} 与 {@code global_reference} 同时存在（
     * {@code zone_id} 不参与本操作：返回的 zone 自己就是标定来源）。
     */
    public Zone zone(CreationParameters params, boolean subdivide) {
        requireParams(params);
        if (params.globalReference() == null) {
            throw HubException.unprocessable(
                    "PUT /zones/fromlocal requires global_reference to anchor the local coordinates");
        }
        double[][] local = verticesOf(params, "PUT /zones/fromlocal");
        if (subdivide) {
            local = PolylineSubdivider.subdivide(local, MAX_SEGMENT_METERS);
        }

        LocalFrame frame = LocalFrame.of(params.globalReference(), params.localReference(),
                params.rotation(), params.meridianConvergence());

        List<Point> wgs84 = new ArrayList<>(local.length);
        List<double[]> controlPoints = new ArrayList<>(local.length);
        for (double[] vertex : local) {
            Point mapped = frame.toWgs84(vertex[0], vertex[1], zOf(vertex));
            wgs84.add(mapped);
            controlPoints.add(new double[]{mapped.x(), mapped.y(), vertex[0], vertex[1]});
        }

        Double declaredRadius = positiveOrNull(params.radius());
        Double radius = declaredRadius != null
                ? declaredRadius
                : maxDistanceFrom(local, params.localReference());

        return new Zone(
                UUID.randomUUID(), null, centroid(wgs84), radius, controlPoints,
                // 少于 3 个控制点解不出仿射，提前标成不完整，避免 /health/zones 再算一次
                controlPoints.size() < 3, null,
                ZoneType.UNKNOWN, TransformationType.GCP,
                null, null, null, true, null, null, null, null,
                null, params.rotation(), params.meridianConvergence(), 1.0,
                params.localReference(), null, null, null, null, null);
    }

    /**
     * 把 {@code CreationParameters} 转成 WGS84 的围栏。
     *
     * <p>支持的三种组合（与规范 description 一致）：
     * <ol>
     *   <li>{@code local_reference} + {@code radius} + {@code zone_id}：圆心围栏</li>
     *   <li>{@code local_coordinates} + {@code global_reference}：切平面近似</li>
     *   <li>{@code local_coordinates} + {@code zone_id}：用既有 zone 的标定</li>
     * </ol>
     * 顶点 ≥ 3 时生成多边形（未闭合则自动补首点）；只有 2 个顶点时必须给 {@code radius}，
     * 退化为以两点中点为圆心的圆形围栏。
     */
    public Fence fence(CreationParameters params, boolean subdivide) {
        requireParams(params);
        Zone frameZone = params.zoneId() == null ? null : zoneLookup.find(params.zoneId());
        Frame frame = frameOf(params, frameZone);

        double[][] local = params.localCoordinates() == null
                ? new double[0][]
                : params.localCoordinates().coordinates();

        if (local.length == 0) {
            // 组合 1：没有几何顶点，靠 local_reference + radius 定位
            if (frameZone == null || frame == null) {
                throw HubException.unprocessable("PUT /fences/fromlocal requires local_coordinates, "
                        + "or local_reference with radius and zone_id");
            }
            Double radius = positiveOrNull(params.radius());
            if (radius == null) {
                throw HubException.unprocessable(
                        "PUT /fences/fromlocal requires a positive radius when local_coordinates is absent");
            }
            double[] center = params.localReference() == null
                    ? new double[]{0d, 0d}
                    : new double[]{params.localReference().x(), params.localReference().y()};
            return fence(new FenceRegion.PointRegion(frame.apply(center)), radius, frameZone);
        }

        if (frame == null) {
            throw HubException.unprocessable("PUT /fences/fromlocal requires either global_reference "
                    + "or zone_id to interpret local_coordinates");
        }
        if (subdivide) {
            local = PolylineSubdivider.subdivide(local, MAX_SEGMENT_METERS);
        }

        List<Point> wgs84 = new ArrayList<>(local.length);
        for (double[] vertex : local) {
            wgs84.add(frame.apply(vertex));
        }

        if (wgs84.size() >= 3) {
            return fence(new FenceRegion.PolygonRegion(ringOf(wgs84)), null, frameZone);
        }
        Double radius = positiveOrNull(params.radius());
        if (wgs84.size() == 2 && radius != null) {
            Point a = wgs84.get(0);
            Point b = wgs84.get(1);
            Point center = Point.of((a.x() + b.x()) / 2d, (a.y() + b.y()) / 2d);
            return fence(new FenceRegion.PointRegion(center), radius, frameZone);
        }
        throw HubException.unprocessable("PUT /fences/fromlocal needs at least 3 local_coordinates vertices, "
                + "or 2 vertices plus radius");
    }

    /** 局部坐标 → WGS84 的一个具体策略；null 表示既没有 zone_id 也没有 global_reference。 */
    @FunctionalInterface
    private interface Frame {
        Point apply(double[] local);
    }

    private Frame frameOf(CreationParameters params, Zone frameZone) {
        if (frameZone != null) {
            boolean needTransformation = frameZone.needsTransformation();
            return vertex -> crsService.toWgs84(pointOf(vertex), "local", frameZone, needTransformation);
        }
        if (params.globalReference() != null) {
            LocalFrame localFrame = LocalFrame.of(params.globalReference(), params.localReference(),
                    params.rotation(), params.meridianConvergence());
            return vertex -> localFrame.toWgs84(vertex[0], vertex[1], zOf(vertex));
        }
        return null;
    }

    private static double[][] verticesOf(CreationParameters params, String operation) {
        LineString coordinates = params.localCoordinates();
        if (coordinates == null || coordinates.coordinates() == null || coordinates.coordinates().length == 0) {
            throw HubException.unprocessable(operation + " requires local_coordinates");
        }
        return coordinates.coordinates();
    }

    private static Point pointOf(double[] vertex) {
        Double z = zOf(vertex);
        return z == null ? Point.of(vertex[0], vertex[1]) : Point.of(vertex[0], vertex[1], z);
    }

    private static Double zOf(double[] vertex) {
        return vertex.length >= 3 ? vertex[2] : null;
    }

    private static Point centroid(List<Point> points) {
        double lon = 0d;
        double lat = 0d;
        for (Point point : points) {
            lon += point.x();
            lat += point.y();
        }
        return Point.of(lon / points.size(), lat / points.size());
    }

    /** 顶点到 local_reference 的最大距离（米）；没有可用的半径时返回 null。 */
    private static Double maxDistanceFrom(double[][] local, Point localReference) {
        double rx = localReference == null ? 0d : localReference.x();
        double ry = localReference == null ? 0d : localReference.y();
        double max = 0d;
        for (double[] vertex : local) {
            max = Math.max(max, Math.hypot(vertex[0] - rx, vertex[1] - ry));
        }
        return max > 0d ? max : null;
    }

    /** 多边形环：未闭合时补首点；维度按"所有顶点都有 z"决定，避免混合维度。 */
    private static Polygon ringOf(List<Point> points) {
        List<Point> closed = new ArrayList<>(points);
        Point first = closed.get(0);
        Point last = closed.get(closed.size() - 1);
        if (first.x() != last.x() || first.y() != last.y()) {
            closed.add(first);
        }
        boolean withZ = closed.stream().allMatch(Point::hasZ);
        double[][] ring = new double[closed.size()][];
        for (int i = 0; i < closed.size(); i++) {
            Point point = closed.get(i);
            ring[i] = withZ
                    ? new double[]{point.x(), point.y(), point.z()}
                    : new double[]{point.x(), point.y()};
        }
        return new Polygon(Polygon.TYPE, new double[][][]{ring});
    }

    private static Fence fence(FenceRegion region, Double radius, Zone frameZone) {
        return new Fence(null, region, radius, null, null, null, null, null, null, null,
                null, null, null, null, "EPSG:4326", frameZone == null ? null : frameZone.id(),
                null, null);
    }

    private static Double positiveOrNull(Double value) {
        return value != null && value > 0 ? value : null;
    }

    private static void requireParams(CreationParameters params) {
        if (params == null) {
            throw HubException.badRequest("request body (CreationParameters) is required");
        }
    }
}
