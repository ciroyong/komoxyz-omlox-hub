package com.komoxyz.hub.ingest.domain;

import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.ingest.repository.ZoneSnapshotRepository;

import java.util.Optional;

/**
 * {@code Location.source} → {@link Zone}。
 *
 * <p>解析顺序是规范语义的一部分：<b>先按 id，再按 foreign_id</b>。
 * 两者撞车时以 id 为准 —— id 是服务端分配的，一定指向唯一一条记录；
 * foreign_id 允许重复（现场手填），拿它覆盖 id 会把位置算到别人家的标定上。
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
