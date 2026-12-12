package com.komoxyz.hub.common.crs;

import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;

/**
 * 坐标系的唯一入口。所有模块（entity / ingest / stream）都只通过它做坐标换算。
 *
 * <p>核心语义：{@code Location.crs} 缺省是 <b>{@code local}</b>，不是 {@code EPSG:4326}。
 * 这是全系统最容易错的假设 —— 当成 4326 会让未声明 crs 的局部坐标直接落库，
 * 数值全错且没有任何报错。
 */
public interface CrsService {

    /**
     * 上报坐标 → WGS84。
     *
     * @param sourceCrs        上报声明的 CRS；null / 空串按 {@code local} 处理
     * @param zone             local 坐标的变换依据；crs 为 EPSG:* 时可为 null
     * @param needTransformation 调用方对 local 的声明；false 表示"这已经是最终坐标"，原样返回
     */
    Point toWgs84(Point source, String sourceCrs, Zone zone, boolean needTransformation);

    /** 缺省要求变换的便捷重载（绝大多数调用点用这个）。 */
    default Point toWgs84(Point source, String sourceCrs, Zone zone) {
        return toWgs84(source, sourceCrs, zone, true);
    }

    /** WGS84 → local（{@code /fences/fromlocal}、订阅投影用）。 */
    Point toLocal(Point wgs84, Zone zone);

    /** WGS84 → 任意放行 CRS（订阅侧投影用）；targetCrs 为空时原样返回。 */
    Point project(Point wgs84, String targetCrs);

    /** 是否在白名单内（含 {@code local}）。 */
    boolean isSupported(String crs);
}
