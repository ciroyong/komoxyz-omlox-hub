package com.komoxyz.hub.ops.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.ops.domain.NormalizedLocationMessage;
import com.komoxyz.hub.ops.domain.OrderedLocationPublisher;
import com.komoxyz.hub.ops.repository.ZoneRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cisco CMX 适配器的两条硬约束：
 * <ul>
 *   <li>FEET 必须转米（坐标与 accuracy 都要转）</li>
 *   <li>坏条目逐条跳过，整体仍按规范回 204；只有缺 zone/zone 不存在才 4xx</li>
 * </ul>
 */
class CiscoAdapterServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper();

    private ZoneRepository zones;
    private CrsService crs;
    private OrderedLocationPublisher publisher;
    private CiscoAdapterService service;

    @BeforeEach
    void setUp() {
        zones = mock(ZoneRepository.class);
        crs = mock(CrsService.class);
        publisher = mock(OrderedLocationPublisher.class);
        service = new CiscoAdapterService(zones, crs, publisher,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void feetCoordinatesAndAccuracyAreConvertedToMeters() throws Exception {
        Zone zone = zone(UUID.randomUUID());
        when(zones.findById("floor-1")).thenReturn(Optional.of(zone));
        when(crs.toWgs84(any(Point.class), eq("local"), eq(zone), anyBoolean()))
                .thenReturn(Point.of(13.4, 52.5));
        when(publisher.publish(any())).thenReturn(true);

        JsonNode body = mapper.readTree("""
                {"locations":[
                  {"macAddress":"AA:BB:CC","mapCoordinate":{"x":10,"y":20},
                   "unit":"FEET","accuracy":3,"floor":"Floor 2","timestamp":1767225600000}
                ]}""");

        CiscoAdapterService.Result result = service.ingest(body, "floor-1");

        assertThat(result.received()).isEqualTo(1);
        assertThat(result.accepted()).isEqualTo(1);
        assertThat(result.skipped()).isZero();

        ArgumentCaptor<NormalizedLocationMessage> captor =
                ArgumentCaptor.forClass(NormalizedLocationMessage.class);
        verify(publisher).publish(captor.capture());
        NormalizedLocationMessage message = captor.getValue();

        assertThat(message.providerId()).isEqualTo("AA:BB:CC");
        assertThat(message.providerType()).isEqualTo("wifi");
        assertThat(message.source()).isEqualTo("floor-1");
        assertThat(message.zoneId()).isEqualTo(zone.id().toString());
        assertThat(message.local()).containsExactly(10 * 0.3048, 20 * 0.3048);
        assertThat(message.wgs84()).containsExactly(13.4, 52.5);
        assertThat(message.accuracy()).isEqualTo(3 * 0.3048);
        assertThat(message.floor()).isEqualTo(2);
        assertThat(message.originalCrs()).isEqualTo("local");
        assertThat(message.derivedFrom()).isEqualTo(NormalizedLocationMessage.DERIVED_LOCATION);
        assertThat(message.timestampGenerated()).isEqualTo(Instant.ofEpochMilli(1767225600000L).atOffset(ZoneOffset.UTC));
    }

    @Test
    void badEntriesAreSkippedWithoutFailingTheBatch() throws Exception {
        Zone zone = zone(UUID.randomUUID());
        when(zones.findById("floor-1")).thenReturn(Optional.of(zone));
        when(crs.toWgs84(any(Point.class), eq("local"), eq(zone), anyBoolean()))
                .thenReturn(Point.of(13.4, 52.5));
        when(publisher.publish(any())).thenReturn(true);

        JsonNode body = mapper.readTree("""
                {"locations":[
                  {"macAddress":"AA:BB:CC","mapCoordinate":{"x":1,"y":2}},
                  {"macAddress":"BAD","unit":"METERS"},
                  {"mapCoordinate":{"x":3,"y":4}}
                ]}""");

        CiscoAdapterService.Result result = service.ingest(body, "floor-1");

        assertThat(result.received()).isEqualTo(3);
        assertThat(result.accepted()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(2);
        verify(publisher).publish(any());
    }

    @Test
    void singleLocationObjectAndForeignIdZoneAreSupported() throws Exception {
        Zone zone = zone(UUID.randomUUID());
        when(zones.findById("floor-1")).thenReturn(Optional.empty());
        when(zones.findAll()).thenReturn(List.of(zone));
        when(crs.toWgs84(any(Point.class), eq("local"), eq(zone), anyBoolean()))
                .thenReturn(Point.of(13.4, 52.5));
        when(publisher.publish(any())).thenReturn(true);

        // 根节点是单条 + zone 用 foreign_id；METERS 不缩放
        JsonNode body = mapper.readTree("""
                {"macAddress":"AA:BB:CC","mapCoordinate":{"x":5,"y":6},"unit":"METERS"}""");

        CiscoAdapterService.Result result = service.ingest(body, "floor-1");

        assertThat(result.accepted()).isEqualTo(1);
        ArgumentCaptor<NormalizedLocationMessage> captor =
                ArgumentCaptor.forClass(NormalizedLocationMessage.class);
        verify(publisher).publish(captor.capture());
        assertThat(captor.getValue().local()).containsExactly(5d, 6d);
        assertThat(captor.getValue().source()).isEqualTo("floor-1");
    }

    @Test
    void missingZoneIdIs400() throws Exception {
        JsonNode body = mapper.readTree("""
                {"locations":{"macAddress":"AA:BB:CC","mapCoordinate":{"x":1,"y":2}}}""");

        assertThatThrownBy(() -> service.ingest(body, null))
                .isInstanceOf(HubException.class)
                .extracting(e -> ((HubException) e).status())
                .isEqualTo(400);
        verify(publisher, never()).publish(any());
    }

    @Test
    void unknownZoneIs404() throws Exception {
        when(zones.findById("floor-x")).thenReturn(Optional.empty());
        when(zones.findAll()).thenReturn(List.of());
        JsonNode body = mapper.readTree("""
                {"locations":{"macAddress":"AA:BB:CC","mapCoordinate":{"x":1,"y":2}}}""");

        assertThatThrownBy(() -> service.ingest(body, "floor-x"))
                .isInstanceOf(HubException.class)
                .extracting(e -> ((HubException) e).status())
                .isEqualTo(404);
    }

    private Zone zone(UUID id) {
        Map<String, Object> json = new HashMap<>();
        json.put("id", id.toString());
        json.put("type", "uwb");
        json.put("foreign_id", "floor-1");
        json.put("ground_control_points", List.of(
                new double[]{13.0, 52.5, 0, 0},
                new double[]{13.001, 52.5, 100, 0},
                new double[]{13.0, 52.501, 0, 100}));
        return mapper.convertValue(json, Zone.class);
    }
}
