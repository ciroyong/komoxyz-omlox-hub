package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.crs.CrsException;
import com.komoxyz.hub.common.model.geo.Point;

/**
 * {@code proximity} 型 zone 的"变换"：<b>不做任何计算</b>。
 *
 * <p>位置就是 zone 的 {@code position} —— "读到即在此"，不是算出来的。
 * 规范明文：proximity zone MUST NOT 有 {@code ground_control_points}。
 *
 * <p>反算没有意义（它没有局部坐标系），{@link #toLocal(Point)} 抛 422，
 * 避免调用方误以为能把 WGS84 转回一份可信的 local 值。
 */
public final class ProximityTransform {

    private final Point position;

    public ProximityTransform(ZoneTransformation.Proximity params) {
        if (params.position() == null) {
            throw CrsException.unprocessable("proximity zone requires a position");
        }
        this.position = params.position();
    }

    public Point toWgs84(Point ignoredLocal) {
        return position;
    }

    public Point toLocal(Point ignoredWgs84) {
        throw CrsException.unprocessable("proximity zone has no local coordinate frame");
    }
}
