package com.komoxyz.hub.history.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.location.Location;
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
 * {@code GET /trackables/{trackable_id}/locations}：某个 trackable 的历史位置序列。
 *
 * <p>与 entity 的 {@code /trackables/{id}/location}（单数，Redis 最新态）互补：
 * 这里只读 PG 历史，按 {@code ts} 倒序，第一条就是"最后已知位置"
 * （规范对该路径的描述是"all locations"，单条与最新一条都落在这个序列里）。
 *
 * <p>规范之外多出 {@code from}/{@code to}/{@code limit} 三个参数：
 * 分区表不允许无范围查询，默认窗口 24h、默认 1000 条、上限 5000 条。
 * {@code geojson} 参数按规范接受，但 {@code position} 恒为 GeoJSON Point，
 * 本实现没有"裸坐标数组"输出模式。
 */
@RestController
public class TrackableHistoryController {

    private final LocationHistoryService history;
    private final HistoryProperties properties;

    public TrackableHistoryController(LocationHistoryService history, HistoryProperties properties) {
        this.history = history;
        this.properties = properties;
    }

    @GetMapping(ApiPaths.TRACKABLES + "/{trackable_id}/locations")
    public List<Location> locations(
            @PathVariable("trackable_id") UUID trackableId,
            @RequestParam(name = "crs", required = false) String crs,
            @RequestParam(name = "zone_id", required = false) String zoneId,
            @RequestParam(name = "geojson", required = false) Boolean geojson,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(name = "limit", required = false) Integer limit) {
        HistoryQuery query = HistoryQuery.of(from, to, limit, crs, zoneId, properties);
        return history.trackableHistory(trackableId, query);
    }
}
