package com.komoxyz.hub.history.support;

import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.enums.ElevationRef;
import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.history.domain.LocationRecord;
import com.komoxyz.hub.history.domain.dto.HistoryQuery;

import org.springframework.stereotype.Component;

/**
 * {@code location_history} 行 → omlox 模型。
 *
 * <p>投影语义与 entity 的 {@code /providers/locations} 保持一致：
 * <ul>
 *   <li>给了 {@code zone_id} → 投到 local，{@code crs} 回 {@code local}</li>
 *   <li>给了 {@code crs} → 按该 CRS 投影</li>
 *   <li>都没给 → 原样返回 WGS84（{@code geom} 恒为 4326）</li>
 * </ul>
 *
 * <p>{@code crs} 字段回的是<b>本次输出坐标的 CRS</b>，不是上报时的原始 CRS：
 * 位置已经被投影到目标坐标系，再回填原始值会让客户端按错误的坐标理解。
 */
@Component
public class HistoryProjection {

    private final CrsService crs;

    public HistoryProjection(CrsService crs) {
        this.crs = crs;
    }

    /**
     * @param zone 非空时投到 local；{@code null} 时按 {@code query.crs()} 投影
     * @return {@code null} 表示该行没有可用坐标（{@code geom} 为空），调用方过滤掉
     */
    public Location toLocation(LocationRecord record, HistoryQuery query, Zone zone) {
        if (record.getLon() == null || record.getLat() == null) {
            return null;
        }
        Point wgs84 = record.getZ() == null
                ? Point.of(record.getLon(), record.getLat())
                : Point.of(record.getLon(), record.getLat(), record.getZ());

        Point position;
        String outputCrs;
        if (zone != null) {
            position = crs.toLocal(wgs84, zone);
            outputCrs = "local";
        } else if (query.crs() != null) {
            position = crs.project(wgs84, query.crs());
            outputCrs = query.crs();
        } else {
            position = wgs84;
            outputCrs = CrsWhitelist.WGS84;
        }

        return new Location(
                position,
                record.getSource(),
                providerType(record.getProviderType()),
                record.getProviderId(),
                record.getTs(),
                record.getTsSent(),
                outputCrs,
                record.getTrackableId() != null,
                toDouble(record.getAccuracy()),
                record.getFloor(),
                toDouble(record.getTrueHeading()),
                toDouble(record.getMagneticHeading()),
                toDouble(record.getHeadingAccuracy()),
                elevationRef(record.getElevationRef()),
                toDouble(record.getSpeed()),
                toDouble(record.getCourse()),
                record.getProperties());
    }

    /** 围栏内 trackable 的最新位置包成 motion；{@code geometry} 留空（需要形状定义，历史表没有）。 */
    public TrackableMotion toMotion(LocationRecord record, Location location) {
        if (record.getTrackableId() == null || location == null) {
            return null;
        }
        return new TrackableMotion(record.getTrackableId(), null, null, null, location, null);
    }

    /** 存量数据里可能有旧/脏类型：兜底 {@code unknown}，不让一行坏数据把整个查询打成 500。 */
    private static ProviderType providerType(String wire) {
        try {
            return ProviderType.from(wire);
        } catch (IllegalArgumentException e) {
            return ProviderType.UNKNOWN;
        }
    }

    private static ElevationRef elevationRef(String value) {
        if (value == null) {
            return null;
        }
        try {
            return ElevationRef.from(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Double toDouble(Float value) {
        return value == null ? null : value.doubleValue();
    }
}
