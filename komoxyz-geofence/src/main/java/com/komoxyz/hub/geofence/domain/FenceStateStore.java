package com.komoxyz.hub.geofence.domain;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 围栏状态存储。
 *
 * <p>写入必须是<b>比较并设置</b>（CAS）而不是普通 {@code put}：
 * 位置消费是顺序的（同 provider 单线程），但<b>超时扫描线程</b>会同时改同一份状态。
 * 普通 put 会让"扫描刚判完 EXIT、消费线程又拿旧状态判了一次"这类竞态静默丢失更新。
 *
 * <p>产出顺序固定：<b>先 CAS 落状态，成功后再发消息</b>。反过来（先发后落）
 * 一旦中间崩溃，重放会再发一次 ENTER。
 */
public interface FenceStateStore {

    Optional<FenceStateSnapshot> get(String providerId, UUID fenceId);

    /** 某 provider 的全部围栏状态（超时扫描用）。 */
    Map<UUID, FenceStateSnapshot> getProvider(String providerId);

    /**
     * 某围栏下的所有 provider 状态（{@code GET /fences/{id}/providers|trackables} 反查用）。
     *
     * <p>返回 {@code provider_id → 快照}。
     *
     * <p><b>为什么不做反向索引</b>（{@code fence:{id} → Set<provider>}）：反向索引的每一条
     * 写入都必须与 CAS 在同一原子操作里维护，否则“状态改了索引没改”会静默漏人；
     * 而 CAS 是 Lua 脚本，再加一份集合的增删会把它变成一处极难测的并发面。
     * 反查端点是管理面低频调用，扫一遍 {@code fence:state:*} 完全可以接受。
     */
    Map<String, FenceStateSnapshot> getFence(UUID fenceId);

    /**
     * 原子比较并设置。
     *
     * @param expected 期望的当前值；{@code null} 表示"不存在"
     * @param next     要写入的值
     * @param ttl      键的存活时间（会刷新）
     * @return {@code true} 表示写入成功；{@code false} 表示当前值已变，调用方应重算
     */
    boolean compareAndSet(String providerId, UUID fenceId, FenceStateSnapshot expected,
                          FenceStateSnapshot next, Duration ttl);

    /** 有状态的 provider（{@code fence:state:*} 的键后缀），超时扫描遍历用。 */
    List<String> providerIds();

    void deleteProvider(String providerId);
}
