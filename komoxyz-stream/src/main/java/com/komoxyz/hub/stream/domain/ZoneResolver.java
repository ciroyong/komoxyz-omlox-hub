package com.komoxyz.hub.stream.domain;

import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.stream.repository.ZoneSnapshotRepository;

import java.util.Optional;

/**
 * {@code Location.source} → {@link Zone}。
 *
 * <p>解析顺序是规范语义的一部分：<b>先按 id，再按 foreign_id</b>。两者撞车时以 id 为准 ——
 * id 是服务端分配的，一定指向唯一一条记录；foreign_id 允许重复（现场手填），
 * 拿它覆盖 id 会把位置投到别人家的标定上。这段顺序必须与 ingest 完全一致，
 * 否则同一条消息在 ingest 里按 A zone 归一化、在 stream 里按 B zone 投影。
 */
public final class ZoneResolver {

    private final ZoneSnapshotRepository zones;

    public ZoneResolver(ZoneSnapshotRepository zones) {
        this.zones = zones;
    }

    public Optional<Zone> resolve(String source) {
        if (source == null || source.isBlank()) {
            return Optional.empty();
        }
        Optional<Zone> byId = zones.findById(source);
        return byId.isPresent() ? byId : zones.findByForeignId(source);
    }
}
