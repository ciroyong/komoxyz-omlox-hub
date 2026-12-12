package com.komoxyz.hub.ops.service;

import com.komoxyz.hub.common.enums.HealthSourceType;
import com.komoxyz.hub.common.enums.ZoneType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.ops.HealthSource;
import com.komoxyz.hub.common.model.ops.HealthSystem;
import com.komoxyz.hub.common.model.ops.HealthWs;
import com.komoxyz.hub.common.transform.AffineTransform2D;
import com.komoxyz.hub.common.transform.GcpAffineSolver;
import com.komoxyz.hub.ops.api.dto.HealthStatus;
import com.komoxyz.hub.ops.api.dto.ZoneHealth;
import com.komoxyz.hub.ops.config.HubInstance;
import com.komoxyz.hub.ops.config.OpsProperties;
import com.komoxyz.hub.ops.repository.EntityCountRepository;
import com.komoxyz.hub.ops.repository.SourceState;
import com.komoxyz.hub.ops.repository.SourceStateRepository;
import com.komoxyz.hub.ops.repository.WsStatsRepository;
import com.komoxyz.hub.ops.repository.ZoneRepository;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 业务健康面（omlox 语义，不是 actuator）。
 *
 * <p>三个维度各有数据源，不能混：
 * <ul>
 *   <li><b>sources</b>：Redis {@code loc:last_ts:*}（SCAN），表示"哪些 provider 最近还在上报"</li>
 *   <li><b>zones</b>：Mongo zone 列表 + {@code loc:latest:*} 的 {@code source} 归属</li>
 *   <li><b>ws</b>：各 stream 实例的 actuator gauge 求和</li>
 * </ul>
 *
 * <p>本类的输出与输入之间没有写操作，纯读；单 zone 额外算 GCP 拟合残差，供现场排障判断
 * "标定是不是漂了"。
 */
@Service
public class HealthService {

    private final SourceStateRepository sources;
    private final ZoneRepository zones;
    private final EntityCountRepository entityCounts;
    private final WsStatsRepository ws;
    private final HubInstance instance;
    private final OpsProperties properties;
    private final Clock clock;

    public HealthService(SourceStateRepository sources, ZoneRepository zones,
                         EntityCountRepository entityCounts, WsStatsRepository ws,
                         HubInstance instance, OpsProperties properties, Clock clock) {
        this.sources = sources;
        this.zones = zones;
        this.entityCounts = entityCounts;
        this.ws = ws;
        this.instance = instance;
        this.properties = properties;
        this.clock = clock;
    }

    public HealthStatus health() {
        long sourceCount = sources.findAll().size();
        long zoneCount = entityCounts.zones();
        return new HealthStatus("UP", OffsetDateTime.now(clock), sourceCount, zoneCount,
                instance.uptimeSeconds(clock));
    }

    public List<HealthSource> sourceSummary() {
        List<HealthSource> result = new ArrayList<>();
        for (SourceState state : sources.findAll()) {
            result.add(source(state));
        }
        return result;
    }

    public HealthSource source(String sourceId) {
        SourceState state = sources.findById(sourceId)
                .orElseThrow(() -> HubException.notFound("source " + sourceId + " does not exist"));
        return source(state);
    }

    public HealthSystem system() {
        List<Zone> all = zones.findAll();
        int iso24730 = (int) all.stream()
                .filter(zone -> zone.type() == ZoneType.ISO_24730)
                .count();
        String config = "komoxyz-hub " + properties.version() + " (tenant=" + properties.tenantId() + ")";
        return new HealthSystem(instance.uptimeSeconds(clock), OffsetDateTime.now(clock), iso24730, config);
    }

    public HealthWs ws() {
        WsStatsRepository.WsCounts counts = ws.aggregate();
        return new HealthWs(counts.clients(), counts.subscribers(),
                null, null, null, null,
                null, null, null, null);
    }

    public List<HealthSource> zoneSummary() {
        Map<String, SourceStateRepository.ZoneActivity> activity = sources.zoneActivity();
        List<HealthSource> result = new ArrayList<>();
        for (Zone zone : zones.findAll()) {
            result.add(zoneSource(zone, activity));
        }
        result.sort(Comparator.comparing(HealthSource::id, Comparator.nullsLast(String::compareTo)));
        return result;
    }

    public ZoneHealth zone(String zoneId) {
        Zone zone = zones.findById(zoneId)
                .orElseThrow(() -> HubException.notFound("zone " + zoneId + " does not exist"));
        Map<String, SourceStateRepository.ZoneActivity> activity = sources.zoneActivity();
        SourceStateRepository.ZoneActivity zoneActivity = activityFor(zone, activity);
        return new ZoneHealth(
                zone.id() == null ? zoneId : zone.id().toString(),
                healthType(zone.type()),
                zoneActivity == null ? null : zoneActivity.providers(),
                zoneActivity == null ? null : zoneActivity.lastUpdate(),
                calibration(zone));
    }

    private HealthSource source(SourceState state) {
        return new HealthSource(
                state.id(),
                healthType(state.providerTypeWire()),
                null,
                state.lastUpdateReceived(),
                null,
                null,
                null,
                null);
    }

    private HealthSource zoneSource(Zone zone,
                                    Map<String, SourceStateRepository.ZoneActivity> activity) {
        SourceStateRepository.ZoneActivity zoneActivity = activityFor(zone, activity);
        return new HealthSource(
                zone.id() == null ? null : zone.id().toString(),
                healthType(zone.type()),
                zoneActivity == null ? null : zoneActivity.providers(),
                zoneActivity == null ? null : zoneActivity.lastUpdate(),
                null,
                null,
                null,
                null);
    }

    private SourceStateRepository.ZoneActivity activityFor(
            Zone zone, Map<String, SourceStateRepository.ZoneActivity> activity) {
        if (zone.id() != null) {
            SourceStateRepository.ZoneActivity byId = activity.get(zone.id().toString());
            if (byId != null) {
                return byId;
            }
        }
        return zone.foreignId() == null ? null : activity.get(zone.foreignId());
    }

    /**
     * GCP 拟合残差 RMS（米）。少于 3 个控制点或求解退化时返回 null——
     * 运维需要区分"没标定"和"标定残差为 0"。
     */
    private Map<String, Object> calibration(Zone zone) {
        List<double[]> controlPoints = zone.groundControlPoints();
        if (controlPoints == null || controlPoints.size() < 3) {
            return null;
        }
        try {
            AffineTransform2D transform = GcpAffineSolver.solve(controlPoints);
            double sumSquares = 0;
            int count = 0;
            for (double[] point : controlPoints) {
                double residual = transform.residualMeters(point[0], point[1], point[2], point[3]);
                sumSquares += residual * residual;
                count++;
            }
            double rms = count == 0 ? 0 : Math.sqrt(sumSquares / count);
            Map<String, Object> calibration = new LinkedHashMap<>();
            calibration.put("residual_rms", rms);
            calibration.put("control_points", count);
            return calibration;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static HealthSourceType healthType(ZoneType type) {
        return type == null ? HealthSourceType.UNKNOWN : healthType(type.wire());
    }

    private static HealthSourceType healthType(String wire) {
        if (wire == null || wire.isBlank()) {
            return HealthSourceType.UNKNOWN;
        }
        try {
            return HealthSourceType.from(wire);
        } catch (IllegalArgumentException e) {
            return HealthSourceType.UNKNOWN;
        }
    }
}
