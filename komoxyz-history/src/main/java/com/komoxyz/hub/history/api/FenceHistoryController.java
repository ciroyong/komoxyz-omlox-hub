package com.komoxyz.hub.history.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.history.config.HistoryProperties;
import com.komoxyz.hub.history.domain.dto.HistoryQuery;
import com.komoxyz.hub.history.service.LocationHistoryService;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 围栏内的位置/运动：
 * <ul>
 *   <li>{@code GET /fences/{fence_id}/locations}</li>
 *   <li>{@code GET /fences/{fence_id}/motions}</li>
 * </ul>
 *
 * <p>围栏几何从 Mongo 只读快照取，换算到 WGS84 后用 PostGIS 判定包含关系；
 * 返回的是<b>窗口内每个 provider/trackable 的最新一条</b>。
 *
 * <p>{@code spatial_query} 参数按规范接受。geofence 的
 * {@code /fences/{id}/providers|trackables} 里 {@code spatial_query=false} 表示
 * "考虑 timeout 的状态机判断"，而历史模块没有 {@code fence:state}，
 * 这里的查询<b>始终是空间的</b>（差异已写进 T07 落地记录）。
 */
@RestController
public class FenceHistoryController {

    private final LocationHistoryService history;
    private final HistoryProperties properties;

    public FenceHistoryController(LocationHistoryService history, HistoryProperties properties) {
        this.history = history;
        this.properties = properties;
    }

    @GetMapping(ApiPaths.FENCES + "/{fence_id}/locations")
    public List<Location> locations(
            @PathVariable("fence_id") UUID fenceId,
            @RequestParam(name = "crs", required = false) String crs,
            @RequestParam(name = "zone_id", required = false) String zoneId,
            @RequestParam(name = "geojson", required = false) Boolean geojson,
            @RequestParam(name = "spatial_query", required = false, defaultValue = "true") boolean spatialQuery,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(name = "limit", required = false) Integer limit) {
        HistoryQuery query = HistoryQuery.of(from, to, limit, crs, zoneId, properties);
        return history.fenceLocations(fenceId, query);
    }

    @GetMapping(ApiPaths.FENCES + "/{fence_id}/motions")
    public List<TrackableMotion> motions(
            @PathVariable("fence_id") UUID fenceId,
            @RequestParam(name = "crs", required = false) String crs,
            @RequestParam(name = "zone_id", required = false) String zoneId,
            @RequestParam(name = "geojson", required = false) Boolean geojson,
            @RequestParam(name = "spatial_query", required = false, defaultValue = "true") boolean spatialQuery,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(name = "limit", required = false) Integer limit) {
        HistoryQuery query = HistoryQuery.of(from, to, limit, crs, zoneId, properties);
        return history.fenceMotions(fenceId, query);
    }
}
