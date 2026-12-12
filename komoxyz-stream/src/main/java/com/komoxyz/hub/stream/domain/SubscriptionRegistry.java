package com.komoxyz.hub.stream.domain;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 订阅注册表（单实例内存）。
 *
 * <p>跨实例<b>不共享</b>：广播模式下每个实例收全量消息、只推自己持有的会话，
 * 所以订阅表天然是进程内的。共享出去反而要处理"实例 A 的会话被实例 B 推送"，
 * 而 B 根本没有那个 socket。
 *
 * <p>三个不变量：
 * <ul>
 *   <li>{@code id} 全局递增且跨 topic 唯一（{@link AtomicLong}，不是"每个 topic 从 1 开始"）</li>
 *   <li>{@link #unregister(long, String)} 校验归属：A 不能取消 B 的订阅</li>
 *   <li>{@link #removeSession(String)} 在连接关闭时调用，否则会话残留、每次都白跑过滤</li>
 * </ul>
 *
 * <p><b>没有</b> {@code unregisterByTopic}：按 topic 取消会误杀同 topic 的其他订阅，
 * 这是刻意的缺失，不是遗漏。
 */
public class SubscriptionRegistry {

    private final AtomicLong sequence = new AtomicLong(1);
    private final Map<Long, Subscription> byId = new ConcurrentHashMap<>();
    private final Map<String, Set<Long>> bySession = new ConcurrentHashMap<>();
    private final Clock clock;

    public SubscriptionRegistry(Clock clock) {
        this.clock = clock;
    }

    public Subscription register(String sessionId, String topic, Map<String, String> params) {
        long id = sequence.getAndIncrement();
        Subscription subscription = new Subscription(id, sessionId, topic, params, OffsetDateTime.now(clock));
        byId.put(id, subscription);
        bySession.computeIfAbsent(sessionId, key -> ConcurrentHashMap.newKeySet()).add(id);
        return subscription;
    }

    /** @return true 表示确实取消了一个属于该会话的订阅 */
    public boolean unregister(long subscriptionId, String sessionId) {
        Subscription subscription = byId.get(subscriptionId);
        if (subscription == null || sessionId == null || !sessionId.equals(subscription.sessionId())) {
            return false;
        }
        byId.remove(subscriptionId);
        Set<Long> owned = bySession.get(sessionId);
        if (owned != null) {
            owned.remove(subscriptionId);
        }
        return true;
    }

    /** 连接关闭时清理：返回被清掉的订阅数，便于日志。 */
    public int removeSession(String sessionId) {
        Set<Long> owned = bySession.remove(sessionId);
        if (owned == null) {
            return 0;
        }
        owned.forEach(byId::remove);
        return owned.size();
    }

    /**
     * 某 topic 下的全部订阅（快照）。
     *
     * <p>返回快照而不是活视图：广播期间客户端可能在别的线程取消订阅，
     * 边遍历边改 {@code ConcurrentHashMap} 不会抛异常，但会漏推或重推。
     * 这里按 id 排序，保证同一批消息在多次推送间的顺序稳定（便于对比测试）。
     */
    public List<Subscription> byTopic(String topic) {
        List<Subscription> matches = new ArrayList<>();
        for (Subscription subscription : byId.values()) {
            if (subscription.topic().equals(topic)) {
                matches.add(subscription);
            }
        }
        matches.sort(Comparator.comparingLong(Subscription::id));
        return matches;
    }

    public Optional<Subscription> find(long subscriptionId) {
        return Optional.ofNullable(byId.get(subscriptionId));
    }

    /** 订阅总数（actuator gauge 用）。 */
    public int size() {
        return byId.size();
    }

    /** 在线会话数。 */
    public int sessionCount() {
        return bySession.size();
    }
}
