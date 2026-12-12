package com.komoxyz.hub.history.service;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.history.domain.LocationRecord;
import com.komoxyz.hub.history.domain.dto.HistoryQuery;
import com.komoxyz.hub.history.repository.FenceSnapshotRepository;
import com.komoxyz.hub.history.repository.LocationHistoryMapper;
import com.komoxyz.hub.history.support.FenceGeometry;
import com.komoxyz.hub.history.support.FenceGeometryBuilder;
import com.komoxyz.hub.history.support.HistoryProjection;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 历史查询与批量写入的唯一入口。
 *
 * <p>三条读路径共享同一个纪律：<b>进 mapper 前已经有 ts 范围</b>
 * （{@link HistoryQuery#of} 负责缺省 24h），service 不再接受"无范围"调用。
 *
 * <p>{@code /fences/{id}/locations|motions} 的语义按规范实现为
 * "窗口内<b>最新</b>的、空间上落在围栏内的位置/运动"：
 * 历史表没有 geofence 的 {@code fence:state}，所以用 PostGIS 直接判定包含关系；
 * 围栏几何从 Mongo 只读快照取，并换算到 WGS84 后再比较。
 */
@Service
public class LocationHistoryService {

    private final LocationHistoryMapper mapper;
    private final FenceSnapshotRepository snapshots;
    private final FenceGeometryBuilder geometry;
    private final HistoryProjection projection;

    public LocationHistoryService(LocationHistoryMapper mapper,
                                  FenceSnapshotRepository snapshots,
                                  FenceGeometryBuilder geometry,
                                  HistoryProjection projection) {
        this.mapper = mapper;
        this.snapshots = snapshots;
        this.geometry = geometry;
        this.projection = projection;
    }

    /**
     * 一批位置落库。由 {@code BatchBuffer} 的刷写线程调用，每次调用是一个独立事务：
     * 半批失败就整批重试（{@code ON CONFLICT} 保证重试不会写重）。
     */
    @Transactional(rollbackFor = Exception.class, timeout = 15)
    public int insertBatch(List<LocationRecord> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        return mapper.batchInsert(records);
    }

    /** 某个 trackable 的历史序列（ts 倒序，limit 截断）。 */
    public List<Location> trackableHistory(UUID trackableId, HistoryQuery query) {
        if (trackableId == null) {
            throw HubException.badRequest("trackable_id is required");
        }
        Zone zone = resolveZone(query);
        List<LocationRecord> rows = mapper.selectByTrackable(
                trackableId, query.from(), query.to(), query.limit());
        return project(rows, query, zone);
    }

    /** 围栏内每个 provider 的最新位置。 */
    public List<Location> fenceLocations(UUID fenceId, HistoryQuery query) {
        FenceGeometry shape = fenceShape(fenceId);
        Zone zone = resolveZone(query);
        List<LocationRecord> rows = latestInFence(shape, query, false);
        return project(rows, query, zone);
    }

    /** 围栏内每个 trackable 的最新运动。 */
    public List<TrackableMotion> fenceMotions(UUID fenceId, HistoryQuery query) {
        FenceGeometry shape = fenceShape(fenceId);
        Zone zone = resolveZone(query);
        List<LocationRecord> rows = latestInFence(shape, query, true);
        return rows.stream()
                .map(row -> {
                    Location location = projection.toLocation(row, query, zone);
                    return location == null ? null : projection.toMotion(row, location);
                })
                .filter(Objects::nonNull)
                .toList();
    }

    private List<LocationRecord> latestInFence(FenceGeometry shape, HistoryQuery query, boolean byTrackable) {
        if (shape instanceof FenceGeometry.PolygonShape polygon) {
            return byTrackable
                    ? mapper.selectLatestInFenceByTrackable(polygon.wkt(), null, null, null,
                    query.from(), query.to(), query.limit())
                    : mapper.selectLatestInFenceByProvider(polygon.wkt(), null, null, null,
                    query.from(), query.to(), query.limit());
        }
        FenceGeometry.CircleShape circle = (FenceGeometry.CircleShape) shape;
        return byTrackable
                ? mapper.selectLatestInFenceByTrackable(null, circle.lon(), circle.lat(), circle.radius(),
                query.from(), query.to(), query.limit())
                : mapper.selectLatestInFenceByProvider(null, circle.lon(), circle.lat(), circle.radius(),
                query.from(), query.to(), query.limit());
    }

    private FenceGeometry fenceShape(UUID fenceId) {
        Fence fence = snapshots.fence(fenceId)
                .orElseThrow(() -> HubException.notFound("fence not found: " + fenceId));
        Zone fenceZone = fence.zoneId() == null ? null : snapshots.zone(fence.zoneId()).orElse(null);
        return geometry.build(fence, fenceZone);
    }

    /**
     * 输出侧的 zone 解析（与输入无关）：
     * {@code zone_id} 给了就必须存在，否则 422；只给 {@code crs=local} 不给 zone 是参数错误。
     */
    private Zone resolveZone(HistoryQuery query) {
        if (query.zoneId() != null) {
            return snapshots.zone(query.zoneId())
                    .orElseThrow(() -> HubException.unprocessable("zone not found: " + query.zoneId()));
        }
        if ("local".equalsIgnoreCase(query.crs())) {
            throw HubException.badRequest("crs=local requires zone_id");
        }
        return null;
    }

    private List<Location> project(List<LocationRecord> rows, HistoryQuery query, Zone zone) {
        return rows.stream()
                .map(row -> projection.toLocation(row, query, zone))
                .filter(Objects::nonNull)
                .toList();
    }
}
