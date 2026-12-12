package com.komoxyz.hub.ingest.domain;

import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.location.Location;

import java.time.OffsetDateTime;

/**
 * 管线前 3 步的中间态：原始上报 + 已解析的 crs / zone / 时间戳 + 实体快照。
 *
 * <p>把它单独拿出来是为了让"哪一步之后可以丢弃哪些字段"变得显式：
 * 第 3 步之后 {@code input.position()} 就只用于回溯（{@code local}），
 * 真正往下走的是第 4 步算出的 wgs84。
 *
 * @param crs              白名单校验后的规范值（{@code LOCAL} / {@code EPSG:xxxx}）
 * @param timestampMillis  用于幂等比较的毫秒值；{@code timestamp_generated} 缺失时等于到达时间
 * @param provider         可能为 null（设备未建档）
 * @param trackable        可能为 null（没有 trackable 引用这个 provider）
 */
public record PipelineContext(
        Location input,
        String crs,
        Zone zone,
        OffsetDateTime generated,
        long timestampMillis,
        LocationProvider provider,
        Trackable trackable) {

    public boolean isLocal() {
        return "LOCAL".equalsIgnoreCase(crs);
    }
}
