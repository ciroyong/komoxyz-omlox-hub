package com.komoxyz.hub.history.domain.dto;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.history.config.HistoryProperties;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * T07 §7「无时间范围时默认 24h」的落地断言。
 *
 * <p>这条规则看起来只是"填个缺省值"，实际是分区表能不能裁剪的前提：
 * {@code from} 一旦为 null，SQL 就会变成全分区扫描。所以这里对
 * 7 个分支逐一钉死，而不是只测 happy path。
 */
class HistoryQueryTest {

    private static final HistoryProperties PROPERTIES = new HistoryProperties(
            "komoxyz-history-consumer",
            "hub_location_normalized",
            "hub_fence_event",
            "hub_collision_event",
            500,
            Duration.ofSeconds(1),
            10_000,
            "default",
            Duration.ofHours(24),
            1000,
            5000,
            "0 5 0 * * ?",
            "90 days",
            "365 days");

    @Test
    void defaultsToLastTwentyFourHoursWhenRangeIsAbsent() {
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);

        HistoryQuery query = HistoryQuery.of(null, null, null, null, null, PROPERTIES);

        // 默认窗口跨度必须恰好是 24h；to 落在调用前后 1 秒内
        assertThat(Duration.between(query.from(), query.to())).isEqualTo(Duration.ofHours(24));
        assertThat(query.to()).isAfterOrEqualTo(before);
        assertThat(query.limit()).isEqualTo(1000);
    }

    @Test
    void missingFromFallsBackRelativeToExplicitTo() {
        OffsetDateTime to = OffsetDateTime.parse("2026-03-10T12:00:00Z");

        HistoryQuery query = HistoryQuery.of(null, to, null, null, null, PROPERTIES);

        assertThat(query.to()).isEqualTo(to);
        assertThat(query.from()).isEqualTo(to.minusHours(24));
    }

    @Test
    void invertedRangeIsRejected() {
        OffsetDateTime from = OffsetDateTime.parse("2026-03-10T12:00:00Z");
        OffsetDateTime to = from.minusMinutes(1);

        assertThatThrownBy(() -> HistoryQuery.of(from, to, null, null, null, PROPERTIES))
                .isInstanceOf(HubException.class)
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(400));
    }

    @Test
    void equalBoundsAreRejectedToo() {
        OffsetDateTime instant = OffsetDateTime.parse("2026-03-10T12:00:00Z");

        assertThatThrownBy(() -> HistoryQuery.of(instant, instant, null, null, null, PROPERTIES))
                .isInstanceOf(HubException.class);
    }

    @Test
    void limitIsClampedToMaximum() {
        HistoryQuery query = HistoryQuery.of(null, null, 999_999, null, null, PROPERTIES);

        assertThat(query.limit()).isEqualTo(5000);
    }

    @Test
    void nonPositiveLimitIsRejected() {
        assertThatThrownBy(() -> HistoryQuery.of(null, null, 0, null, null, PROPERTIES))
                .isInstanceOf(HubException.class)
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(400));
    }

    @Test
    void blankCrsAndZoneBecomeNull() {
        HistoryQuery query = HistoryQuery.of(null, null, 10, "  ", " ", PROPERTIES);

        assertThat(query.crs()).isNull();
        assertThat(query.zoneId()).isNull();
        assertThat(query.localProjection()).isFalse();
    }

    @Test
    void localProjectionTriggersOnZoneOrCrsLocal() {
        assertThat(HistoryQuery.of(null, null, 10, null, "berlin", PROPERTIES).localProjection())
                .isTrue();
        assertThat(HistoryQuery.of(null, null, 10, "local", null, PROPERTIES).localProjection())
                .isTrue();
        assertThat(HistoryQuery.of(null, null, 10, "EPSG:32632", null, PROPERTIES).localProjection())
                .isFalse();
    }

    @Test
    void valuesAreTrimmed() {
        HistoryQuery query = HistoryQuery.of(null, null, 10, " EPSG:32632 ", " berlin ", PROPERTIES);

        assertThat(query.crs()).isEqualTo("EPSG:32632");
        assertThat(query.zoneId()).isEqualTo("berlin");
    }
}
