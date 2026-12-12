package com.komoxyz.hub.ops.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.enums.HealthSourceType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.ops.HealthSource;
import com.komoxyz.hub.common.model.ops.HealthSystem;
import com.komoxyz.hub.common.model.ops.HealthWs;
import com.komoxyz.hub.ops.api.dto.ZoneHealth;
import com.komoxyz.hub.ops.config.HubInstance;
import com.komoxyz.hub.ops.config.OpsProperties;
import com.komoxyz.hub.ops.repository.EntityCountRepository;
import com.komoxyz.hub.ops.repository.SourceState;
import com.komoxyz.hub.ops.repository.SourceStateRepository;
import com.komoxyz.hub.ops.repository.WsStatsRepository;
import com.komoxyz.hub.ops.repository.ZoneRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 健康面：三个维度各取各的数据源，不混用。
 * 单 zone 必须带 GCP 拟合残差（现场判断标定是否漂移）。
 */
class HealthServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper();

    private SourceStateRepository sources;
    private ZoneRepository zones;
    private EntityCountRepository entityCounts;
    private WsStatsRepository ws;
    private HealthService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        sources = mock(SourceStateRepository.class);
        zones = mock(ZoneRepository.class);
        entityCounts = mock(EntityCountRepository.class);
        ws = mock(WsStatsRepository.class);
        service = new HealthService(sources, zones, entityCounts, ws,
                new HubInstance(clock), properties(), clock);
    }

    @Test
    void sourceSummaryUsesLastTimestampAndProviderType() {
        when(sources.findAll()).thenReturn(List.of(
                new SourceState("AA:BB:CC", 1767225600000L, "uwb")));

        List<HealthSource> result = service.sourceSummary();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("AA:BB:CC");
        assertThat(result.get(0).type()).isEqualTo(HealthSourceType.UWB);
        assertThat(result.get(0).lastUpdateReceived())
                .isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
    }

    @Test
    void unknownSourceIs404() {
        when(sources.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.source("missing"))
                .isInstanceOf(HubException.class)
                .extracting(e -> ((HubException) e).status())
                .isEqualTo(404);
    }

    @Test
    void zoneHealthIncludesCalibrationResidual() {
        UUID id = UUID.randomUUID();
        Zone zone = zone(id, "uwb", List.of(
                new double[]{13.0, 52.5, 0, 0},
                new double[]{13.001, 52.5, 100, 0},
                new double[]{13.0, 52.501, 0, 100},
                new double[]{13.0005, 52.5005, 50, 50}));
        when(zones.findById(id.toString())).thenReturn(Optional.of(zone));
        when(sources.zoneActivity()).thenReturn(Map.of());

        ZoneHealth health = service.zone(id.toString());

        assertThat(health.id()).isEqualTo(id.toString());
        assertThat(health.type()).isEqualTo(HealthSourceType.UWB);
        assertThat(health.calibration()).isNotNull();
        assertThat(health.calibration().get("control_points")).isEqualTo(4);
        assertThat((Double) health.calibration().get("residual_rms")).isBetween(0d, 50d);
    }

    @Test
    void zoneWithoutEnoughControlPointsHasNoCalibration() {
        UUID id = UUID.randomUUID();
        Zone zone = zone(id, "uwb", List.of(new double[]{13.0, 52.5, 0, 0}));
        when(zones.findById(id.toString())).thenReturn(Optional.of(zone));
        when(sources.zoneActivity()).thenReturn(Map.of());

        ZoneHealth health = service.zone(id.toString());

        assertThat(health.calibration()).isNull();
    }

    @Test
    void systemCountsIso24730ZonesAndReportsConfig() {
        when(zones.findAll()).thenReturn(List.of(
                zone(UUID.randomUUID(), "uwb", List.of()),
                zone(UUID.randomUUID(), "iso-24730", List.of())));

        HealthSystem system = service.system();

        assertThat(system.iso24730Connections()).isEqualTo(1);
        assertThat(system.config()).contains("komoxyz-hub 1.0.0");
    }

    @Test
    void wsAggregatesStreamInstanceMetrics() {
        when(ws.aggregate()).thenReturn(new WsStatsRepository.WsCounts(3, 9));

        HealthWs health = service.ws();

        assertThat(health.numberOfClients()).isEqualTo(3);
        assertThat(health.numberOfSubscribers()).isEqualTo(9);
    }

    private Zone zone(UUID id, String type, List<double[]> gcps) {
        Map<String, Object> json = new HashMap<>();
        json.put("id", id.toString());
        json.put("type", type);
        json.put("ground_control_points", gcps);
        return mapper.convertValue(json, Zone.class);
    }

    private static OpsProperties properties() {
        return new OpsProperties("default", "1.0.0", "1.2.1", "komoxyz",
                Duration.ofSeconds(30), Duration.ofHours(24), Duration.ofDays(7), Duration.ofDays(30),
                "trial@komoxyz.local", "lock:license:lease", "komoxyz-stream",
                "hub_location_normalized", 500, Duration.ofSeconds(2));
    }
}
