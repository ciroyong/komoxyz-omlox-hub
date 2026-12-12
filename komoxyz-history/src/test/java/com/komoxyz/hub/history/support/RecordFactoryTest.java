package com.komoxyz.hub.history.support;

import com.komoxyz.hub.history.domain.FenceEventRecord;
import com.komoxyz.hub.history.domain.LocationRecord;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 消息 → 记录行的纯函数断言（T07 §7 里"时间戳回退"与"幂等键"两条）。
 *
 * <p>为什么不连库：这里要守的是<b>确定性</b>（同一条消息永远同一个 id），
 * 与 PG 无关；一旦引入容器，反而看不清是哪一侧坏了。
 */
class RecordFactoryTest {

    private static final OffsetDateTime INGESTED_AT =
            OffsetDateTime.parse("2026-03-10T12:00:00Z");
    private static final UUID TRACKABLE = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private final LocationRecordFactory locations = new LocationRecordFactory();
    private final FenceEventRecordFactory events = new FenceEventRecordFactory();

    private static LocationMessageView location(OffsetDateTime generated, double[] wgs84,
                                                String elevationRef, String originalCrs) {
        return new LocationMessageView(
                "prov-1", "uwb", "zone-1", "berlin", TRACKABLE.toString(),
                wgs84, null, originalCrs,
                generated, generated == null ? null : generated.plusNanos(5_000_000),
                0.3d, 2, 1.2d, 87.0d,
                Map.of("k", "v"), elevationRef, "LOCATION");
    }

    @Test
    void missingTimestampFallsBackToIngestedAt() {
        LocationRecord record = locations.from(location(null, new double[]{11.5, 48.1}, null, null),
                INGESTED_AT);

        assertThat(record.getTs()).isEqualTo(INGESTED_AT);
        assertThat(record.getIngestedAt()).isEqualTo(INGESTED_AT);
    }

    @Test
    void providedTimestampIsKeptVerbatim() {
        OffsetDateTime generated = OffsetDateTime.parse("2026-03-10T11:59:58Z");

        LocationRecord record = locations.from(location(generated, new double[]{11.5, 48.1}, null, null),
                INGESTED_AT);

        assertThat(record.getTs()).isEqualTo(generated);
        assertThat(record.getTsSent()).isEqualTo(generated.plusNanos(5_000_000));
    }

    @Test
    void deterministicIdIsStableAndSensitiveToTs() {
        OffsetDateTime ts = OffsetDateTime.parse("2026-03-10T11:59:58Z");

        UUID first = LocationRecordFactory.deterministicId("prov-1", ts, "zone-1");
        UUID same = LocationRecordFactory.deterministicId("prov-1", ts, "zone-1");
        UUID otherTs = LocationRecordFactory.deterministicId("prov-1", ts.plusNanos(1), "zone-1");
        UUID otherSource = LocationRecordFactory.deterministicId("prov-1", ts, "foreign-9");

        assertThat(same).isEqualTo(first);
        assertThat(otherTs).isNotEqualTo(first);
        assertThat(otherSource).isNotEqualTo(first);
    }

    @Test
    void sameInstantInDifferentOffsetsProducesSameId() {
        OffsetDateTime utc = OffsetDateTime.parse("2026-03-10T11:59:58Z");
        OffsetDateTime berlin = utc.withOffsetSameInstant(ZoneOffset.ofHours(1));

        assertThat(LocationRecordFactory.deterministicId("prov-1", berlin, "zone-1"))
                .isEqualTo(LocationRecordFactory.deterministicId("prov-1", utc, "zone-1"));
    }

    @Test
    void recordWithoutWgs84KeepsNullCoordinatesButStaysRecorded() {
        LocationRecord record = locations.from(location(INGESTED_AT, null, null, null), INGESTED_AT);

        assertThat(record.getLon()).isNull();
        assertThat(record.getLat()).isNull();
        assertThat(record.getProviderId()).isEqualTo("prov-1");
    }

    @Test
    void altitudeComesFromThirdComponent() {
        LocationRecord withZ = locations.from(
                location(INGESTED_AT, new double[]{11.5, 48.1, 512.5}, null, null), INGESTED_AT);
        LocationRecord withoutZ = locations.from(
                location(INGESTED_AT, new double[]{11.5, 48.1}, null, null), INGESTED_AT);

        assertThat(withZ.getZ()).isEqualTo(512.5);
        assertThat(withoutZ.getZ()).isNull();
    }

    @Test
    void dirtyElevationRefIsDroppedInsteadOfFailingTheBatch() {
        LocationRecord record = locations.from(
                location(INGESTED_AT, new double[]{11.5, 48.1}, "ellipsoid", null), INGESTED_AT);

        assertThat(record.getElevationRef()).isNull();
    }

    @Test
    void missingOriginalCrsDefaultsToLocal() {
        LocationRecord blank = locations.from(
                location(INGESTED_AT, new double[]{11.5, 48.1}, null, "  "), INGESTED_AT);
        LocationRecord given = locations.from(
                location(INGESTED_AT, new double[]{11.5, 48.1}, null, "EPSG:32632"), INGESTED_AT);

        assertThat(blank.getCrs()).isEqualTo("local");
        assertThat(given.getCrs()).isEqualTo("EPSG:32632");
    }

    private static FenceEventMessageView fenceEvent(String wireType, OffsetDateTime entry,
                                                    OffsetDateTime exit) {
        return new FenceEventMessageView(
                UUID.randomUUID(), UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"), wireType,
                "prov-1", TRACKABLE, List.of(TRACKABLE), null,
                entry, exit, Map.of("derived_from", "LOCATION"));
    }

    @Test
    void wireEventTypesMapToDatabaseCheckValues() {
        assertThat(events.from(fenceEvent("region_entry", INGESTED_AT, null), INGESTED_AT).getEventType())
                .isEqualTo("ENTER");
        assertThat(events.from(fenceEvent("region_exit", null, INGESTED_AT), INGESTED_AT).getEventType())
                .isEqualTo("EXIT");
        assertThat(events.from(fenceEvent("UPDATE", INGESTED_AT, null), INGESTED_AT).getEventType())
                .isEqualTo("UPDATE");
    }

    @Test
    void unknownWireEventTypeIsSkippedNotThrown() {
        assertThat(events.from(fenceEvent("region_enter", INGESTED_AT, null), INGESTED_AT)).isNull();
    }

    @Test
    void entryAndExitKeepTheirOwnTimestamps() {
        OffsetDateTime entry = OffsetDateTime.parse("2026-03-10T11:00:00Z");
        OffsetDateTime exit = OffsetDateTime.parse("2026-03-10T11:30:00Z");

        assertThat(events.from(fenceEvent("region_entry", entry, exit), INGESTED_AT).getTs())
                .isEqualTo(entry);
        assertThat(events.from(fenceEvent("region_exit", entry, exit), INGESTED_AT).getTs())
                .isEqualTo(exit);
    }

    @Test
    void eventWithoutAnyTimeFallsBackToIngestedAt() {
        FenceEventRecord record = events.from(fenceEvent("region_entry", null, null), INGESTED_AT);

        assertThat(record.getTs()).isEqualTo(INGESTED_AT);
    }

    @Test
    void derivedFromIsLiftedOutOfProperties() {
        assertThat(events.from(fenceEvent("region_entry", INGESTED_AT, null), INGESTED_AT)
                .getDerivedFrom()).isEqualTo("LOCATION");
    }

    @Test
    void eventIdIsDeterministicPerTypeAndTimestamp() {
        UUID fence = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

        UUID enter = FenceEventRecordFactory.deterministicId(fence, "prov-1", TRACKABLE, "ENTER", INGESTED_AT);
        UUID sameEnter = FenceEventRecordFactory.deterministicId(fence, "prov-1", TRACKABLE, "ENTER", INGESTED_AT);
        UUID exit = FenceEventRecordFactory.deterministicId(fence, "prov-1", TRACKABLE, "EXIT", INGESTED_AT);

        assertThat(sameEnter).isEqualTo(enter);
        assertThat(exit).isNotEqualTo(enter);
    }
}
