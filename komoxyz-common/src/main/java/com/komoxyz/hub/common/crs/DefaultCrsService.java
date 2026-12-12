package com.komoxyz.hub.common.crs;

import com.komoxyz.hub.common.model.entity.Anchor;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.transform.AffineTransform2D;
import com.komoxyz.hub.common.transform.BenchmarkTransform;
import com.komoxyz.hub.common.transform.GcpAffineSolver;
import com.komoxyz.hub.common.transform.IdentityTransform;
import com.komoxyz.hub.common.transform.ProjectionSupport;
import com.komoxyz.hub.common.transform.ProximityTransform;
import com.komoxyz.hub.common.transform.ZoneTransformation;
import com.komoxyz.hub.common.transform.ZoneTransformationFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link CrsService} 的默认实现：按 zone 的变换类型分派到四套数学。
 *
 * <p>仿射解按 zone 缓存：{@link GcpAffineSolver#solve} 是 O(N) 但含高斯消元，
 * 每条位置上报都重算会在 5 万点/秒下成为热点。缓存在 zone 变化时由
 * {@code hub.entity.changed} 触发的重建来处理（entity 模块负责调用 {@link #invalidate()}）。
 */
public final class DefaultCrsService implements CrsService {

    private static final int CACHE_LIMIT = 1000;

    private final CrsWhitelist whitelist;
    private final AnchorResolver anchorResolver;
    private final ProjectionSupport projections = new ProjectionSupport();
    private final Map<Zone, AffineTransform2D> affineCache = new ConcurrentHashMap<>();

    public DefaultCrsService(CrsWhitelist whitelist, AnchorResolver anchorResolver) {
        this.whitelist = whitelist;
        this.anchorResolver = anchorResolver;
    }

    public DefaultCrsService() {
        this(CrsWhitelist.defaults(), null);
    }

    @Override
    public Point toWgs84(Point source, String sourceCrs, Zone zone, boolean needTransformation) {
        if (source == null) {
            throw CrsException.unprocessable("position is required");
        }
        String effective = normalize(sourceCrs);
        if (CrsWhitelist.LOCAL.equals(effective)) {
            if (!needTransformation) {
                // 调用方明确声明"这已经是最终坐标"：local 只是标签，不做变换
                return source;
            }
            if (zone == null) {
                throw CrsException.unprocessable("local coordinate requires a resolvable zone");
            }
            return localToWgs84(source, zone);
        }
        if (CrsWhitelist.WGS84.equals(effective)) {
            return source;
        }
        whitelist.require(effective);
        double[] lonLat = projections.unprojectToWgs84(source.x(), source.y(), effective);
        return source.hasZ() ? Point.of(lonLat[0], lonLat[1], source.z()) : Point.of(lonLat[0], lonLat[1]);
    }

    @Override
    public Point toLocal(Point wgs84, Zone zone) {
        if (wgs84 == null) {
            throw CrsException.unprocessable("position is required");
        }
        if (zone == null) {
            throw CrsException.unprocessable("local coordinate requires a resolvable zone");
        }
        ZoneTransformation transformation = ZoneTransformationFactory.of(zone);
        return switch (transformation) {
            case ZoneTransformation.Gcp ignored -> applyAffineInverse(wgs84, solveAffine(zone, transformation));
            case ZoneTransformation.Benchmark benchmark -> new BenchmarkTransform(benchmark, projections).toLocal(wgs84);
            case ZoneTransformation.Proximity proximity -> new ProximityTransform(proximity).toLocal(wgs84);
            case ZoneTransformation.None ignored -> new IdentityTransform().toLocal(wgs84);
        };
    }

    @Override
    public Point project(Point wgs84, String targetCrs) {
        if (wgs84 == null) {
            throw CrsException.unprocessable("position is required");
        }
        String target = normalize(targetCrs);
        if (CrsWhitelist.WGS84.equals(target)) {
            return wgs84;
        }
        if (CrsWhitelist.LOCAL.equals(target)) {
            throw CrsException.unprocessable("projection to 'local' requires a zone; use toLocal()");
        }
        whitelist.require(target);
        double[] xy = projections.projectFromWgs84(wgs84.x(), wgs84.y(), target);
        return wgs84.hasZ() ? Point.of(xy[0], xy[1], wgs84.z()) : Point.of(xy[0], xy[1]);
    }

    @Override
    public boolean isSupported(String crs) {
        return whitelist.allow(normalize(crs));
    }

    /** zone 变更后清理仿射缓存；由 entity 模块在收到 {@code hub.entity.changed} 后调用。 */
    public void invalidate() {
        affineCache.clear();
    }

    private Point localToWgs84(Point source, Zone zone) {
        ZoneTransformation transformation = ZoneTransformationFactory.of(zone);
        return switch (transformation) {
            case ZoneTransformation.Gcp ignored -> applyAffine(source, solveAffine(zone, transformation));
            case ZoneTransformation.Benchmark benchmark -> new BenchmarkTransform(benchmark, projections).toWgs84(source);
            case ZoneTransformation.Proximity proximity -> new ProximityTransform(proximity).toWgs84(source);
            case ZoneTransformation.None ignored -> new IdentityTransform().toWgs84(source);
        };
    }

    private Point applyAffine(Point local, AffineTransform2D affine) {
        double[] lonLat = affine.localToWgs84(local.x(), local.y());
        return local.hasZ() ? Point.of(lonLat[0], lonLat[1], local.z()) : Point.of(lonLat[0], lonLat[1]);
    }

    private Point applyAffineInverse(Point wgs84, AffineTransform2D affine) {
        double[] xy = affine.wgs84ToLocal(wgs84.x(), wgs84.y());
        return wgs84.hasZ() ? Point.of(xy[0], xy[1], wgs84.z()) : Point.of(xy[0], xy[1]);
    }

    private AffineTransform2D solveAffine(Zone zone, ZoneTransformation transformation) {
        AffineTransform2D cached = affineCache.get(zone);
        if (cached != null) {
            return cached;
        }
        List<double[]> controlPoints = controlPointsOf(zone, (ZoneTransformation.Gcp) transformation);
        AffineTransform2D solved = GcpAffineSolver.solve(controlPoints);
        if (affineCache.size() >= CACHE_LIMIT) {
            affineCache.clear();
        }
        affineCache.put(zone, solved);
        return solved;
    }

    /**
     * 控制点来源：优先 {@code ground_control_points}；为空时从 {@code anchor_ids} 推导，
     * 只取<b>双坐标齐备</b>的 anchor（记忆 §3 第 10 条），缺一半的跳过而不是报错。
     */
    private List<double[]> controlPointsOf(Zone zone, ZoneTransformation.Gcp gcp) {
        List<double[]> points = new ArrayList<>();
        if (gcp.groundControlPoints() != null) {
            points.addAll(gcp.groundControlPoints());
        }
        if (points.isEmpty() && anchorResolver != null && gcp.anchorIds() != null) {
            for (String anchorId : gcp.anchorIds()) {
                Anchor anchor = anchorResolver.find(anchorId);
                if (anchor == null || !anchor.hasCompleteCoordinates()) {
                    continue;
                }
                points.add(new double[]{
                        anchor.georeferencedPosition().x(),
                        anchor.georeferencedPosition().y(),
                        anchor.localPosition().x(),
                        anchor.localPosition().y()
                });
            }
        }
        if (points.isEmpty()) {
            throw CrsException.unprocessable("gcp zone " + zone.id() + " has no usable control points");
        }
        return points;
    }

    private static String normalize(String crs) {
        if (crs == null || crs.isBlank()) {
            return CrsWhitelist.LOCAL;
        }
        return crs.trim().toUpperCase(java.util.Locale.ROOT);
    }
}
