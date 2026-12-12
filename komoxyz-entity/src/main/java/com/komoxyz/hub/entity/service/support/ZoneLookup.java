package com.komoxyz.hub.entity.service.support;

import com.komoxyz.hub.common.model.entity.Zone;

import java.util.UUID;

/**
 * 按 id 取 zone 的窄接口。
 *
 * <p>不直接依赖 {@code EntityService<Zone>}：{@code fromlocal} 只是"读一个 zone 当标定依据"，
 * 用窄接口可以让单测不启动 Mongo，也不会把 CRUD 权限带进纯计算流程。
 *
 * @throws com.komoxyz.hub.common.error.HubException 404，zone 不存在时
 */
@FunctionalInterface
public interface ZoneLookup {

    Zone find(UUID zoneId);
}
