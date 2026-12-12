package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.model.geo.Point;

/**
 * {@code none} 型 zone：坐标已经是最终值，两个方向都直通。
 *
 * <p>不在这里"顺手校验是否已经是 WGS84" —— 规范允许 {@code none} 表示
 * "不需要变换"，具体是否可信由调用方（{@code need_transformation}）声明。
 */
public final class IdentityTransform {

    public Point toWgs84(Point local) {
        return local;
    }

    public Point toLocal(Point wgs84) {
        return wgs84;
    }
}
