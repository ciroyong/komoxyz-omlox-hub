package com.komoxyz.hub.ingest.domain;

import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.rule.RuleSet;

/**
 * 择优规则的来源：trackable 级优先，其次全局默认。
 *
 * <p>为什么不直接把 RuleSet 塞进管线参数：全局规则在 Redis（{@code ruleset:default}），
 * trackable 级规则在实体快照里，两者的读取与失效节奏不同，混在管线里会让单测必须造两套存储。
 */
public interface RuleSetSource {

    /**
     * @param trackable 可为 null（该 provider 还没关联 trackable）
     * @return 永不为 null；没有配置时返回空规则集
     */
    RuleSet resolve(Trackable trackable);

    /** 失效缓存（收到 {@code hub_entity_changed} 的 {@code locating_ruleset} 时调用）。 */
    void invalidate();
}
