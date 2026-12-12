package com.komoxyz.hub.geofence.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.geofence.service.OccupancyService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * omlox 的四个“谁在谁里面”反查端点。
 *
 * <p><b>为什么由 geofence 提供</b>：答案只在 {@code fence:state} 里（见 {@link OccupancyService}）。
 * 网关把这四条路径按最具体优先指到本服务，其余 {@code /fences/**}、{@code /trackables/**}
 * 仍然归 entity —— 客户端不需要知道内部怎么分。
 *
 * <p>四个端点都是只读 GET，没有 ownership 过滤：它们描述的是“当前事实”，
 * 与“谁能修改这个对象”是两件事；拿不到对象时按规范回 404。
 */
@RestController
public class OccupancyController {

    private final OccupancyService occupancy;

    public OccupancyController(OccupancyService occupancy) {
        this.occupancy = occupancy;
    }

    @GetMapping(ApiPaths.PROVIDERS + "/{providerId}/fences")
    public List<Fence> fencesOfProvider(
            @PathVariable String providerId,
            @RequestParam(name = "spatial_query", required = false, defaultValue = "false") boolean spatialQuery) {
        return occupancy.fencesOfProvider(providerId, spatialQuery);
    }

    @GetMapping(ApiPaths.TRACKABLES + "/{trackableId}/fences")
    public List<Fence> fencesOfTrackable(
            @PathVariable UUID trackableId,
            @RequestParam(name = "spatial_query", required = false, defaultValue = "false") boolean spatialQuery) {
        return occupancy.fencesOfTrackable(trackableId.toString(), spatialQuery);
    }

    @GetMapping(ApiPaths.FENCES + "/{fenceId}/providers")
    public List<LocationProvider> providersInFence(
            @PathVariable UUID fenceId,
            @RequestParam(name = "spatial_query", required = false, defaultValue = "false") boolean spatialQuery) {
        return occupancy.providersInFence(fenceId, spatialQuery);
    }

    @GetMapping(ApiPaths.FENCES + "/{fenceId}/trackables")
    public List<Trackable> trackablesInFence(
            @PathVariable UUID fenceId,
            @RequestParam(name = "spatial_query", required = false, defaultValue = "false") boolean spatialQuery) {
        return occupancy.trackablesInFence(fenceId, spatialQuery);
    }
}
