package com.komoxyz.hub.history.support;

import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.history.domain.dto.LocationPoint;

import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 围栏定义 → WGS84 的查询形状。
 *
 * <p>围栏的 {@code region} 是<b>围栏自己的 CRS</b>（缺省 {@code local}，不是 4326），
 * 而 {@code location_history.geom} 恒为 4326。不换算直接比较，等于拿两套坐标做包含判定，
 * 结果全错且不报错。
 *
 * <p>{@code local} 需要 zone 的标定参数：{@code zone_id} 缺失或 zone 不可解析时回 422，
 * 不能"宽容地"当成 4326 —— 那会把一个区域的所有位置判成在外。
 */
@Component
public class FenceGeometryBuilder {

    private final CrsService crs;

    public FenceGeometryBuilder(CrsService crs) {
        this.crs = crs;
    }

    public FenceGeometry build(Fence fence, Zone fenceZone) {
        if (fence == null || fence.region() == null) {
            throw HubException.unprocessable("fence region is required");
        }
        return switch (fence.region()) {
            case FenceRegion.PolygonRegion polygon -> new FenceGeometry.PolygonShape(toWkt(polygon, fence, fenceZone));
            case FenceRegion.PointRegion point -> circle(point, fence, fenceZone);
        };
    }

    private FenceGeometry.CircleShape circle(FenceRegion.PointRegion region, Fence fence, Zone zone) {
        if (fence.radius() == null || fence.radius() <= 0) {
            throw HubException.unprocessable("point fence " + fence.id() + " requires a positive radius");
        }
        Point point = region.point();
        if (point == null || point.coordinates() == null || point.coordinates().length < 2) {
            throw HubException.unprocessable("fence " + fence.id() + " has an empty point region");
        }
        Point center = Point.of(point.coordinates()[0], point.coordinates()[1]);
        LocationPoint wgs84 = toWgs84(center, fence, zone);
        return new FenceGeometry.CircleShape(wgs84.lon(), wgs84.lat(), fence.radius());
    }

    private String toWkt(FenceRegion.PolygonRegion region, Fence fence, Zone zone) {
        double[][][] rings = region.polygon().coordinates();
        StringBuilder wkt = new StringBuilder("POLYGON(");
        for (int r = 0; r < rings.length; r++) {
            if (rings[r] == null || rings[r].length < 3) {
                throw HubException.unprocessable("fence " + fence.id() + " has an invalid polygon ring");
            }
            if (r > 0) {
                wkt.append(',');
            }
            wkt.append('(');
            for (int v = 0; v < rings[r].length; v++) {
                double[] vertex = rings[r][v];
                if (vertex == null || vertex.length < 2) {
                    throw HubException.unprocessable("fence " + fence.id() + " has an invalid polygon vertex");
                }
                LocationPoint point = toWgs84(Point.of(vertex[0], vertex[1]), fence, zone);
                if (v > 0) {
                    wkt.append(',');
                }
                wkt.append(point.wkt());
            }
            wkt.append(')');
        }
        return wkt.append(')').toString();
    }

    private LocationPoint toWgs84(Point source, Fence fence, Zone zone) {
        String fenceCrs = fence.effectiveCrs();
        if (isLocal(fenceCrs)) {
            if (zone == null) {
                throw HubException.unprocessable("fence " + fence.id()
                        + " uses local coordinates but zone " + fence.zoneId() + " is not resolvable");
            }
            Point wgs84 = crs.toWgs84(source, fenceCrs, zone, zone.needsTransformation());
            return new LocationPoint(wgs84.x(), wgs84.y());
        }
        if (!crs.isSupported(fenceCrs)) {
            throw HubException.badRequest("fence crs not allowed: " + fenceCrs);
        }
        Point wgs84 = crs.toWgs84(source, fenceCrs, null, true);
        return new LocationPoint(wgs84.x(), wgs84.y());
    }

    private static boolean isLocal(String crs) {
        return "local".equals(crs.trim().toLowerCase(Locale.ROOT));
    }
}
