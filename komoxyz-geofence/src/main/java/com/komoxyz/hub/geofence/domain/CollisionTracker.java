package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.enums.CollisionEventType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 碰撞三阶段状态机（内存）：{@code collision_start → colliding* → collision_end}。
 *
 * <p><b>为什么放内存</b>：碰撞是"这一对 trackable 现在挨着吗"，属于瞬时判定，
 * 不是需要跨实例一致的状态。真正需要持久化的是事件本身（落 PG 由 T07 负责）。
 * 代价是：多实例部署时每个实例只看得到自己消费到的 provider，
 * 跨实例的碰撞会漏 —— 与顺序消费的分片语义一致，单实例部署（当前形态）没有这个问题。
 * 这一点必须显式记下来，不能在缩容/扩容时才发现。
 *
 * <p>持续事件 {@code colliding} 按 {@code colliding-interval-ms} 周期重发：
 * 规范里它是"还在碰"的心跳，订阅方不能把它当成新的碰撞开始。
 */
public final class CollisionTracker {

    /**
     * 参与碰撞的一方的完整信息。
     *
     * <p>同时保留米制平面坐标（几何判定用）与经纬度（事件里要原样填 {@code position}）：
     * 只留米制坐标的话，事件里就只剩一个投影过的点，下游无法再当 WGS84 用。
     */
    public record Subject(UUID trackableId, double xMeters, double yMeters, double radiusMeters,
                          Integer floor, double longitude, double latitude) {
    }

    /**
     * 一次碰撞相位变化。
     *
     * @param type       开始/持续/结束
     * @param pair       有序对（first &lt; second）
     * @param first      有序对中的第一方
     * @param second     有序对中的第二方
     * @param startTime  首次相交的时刻（START 与 COLLIDING 都带）
     * @param endTime    分离时刻（只有 END 带）
     * @param centerDistanceMeters 两圆心距离（米）
     */
    public record CollisionSignal(CollisionEventType type, CollisionDetector.Pair pair,
                                  Subject first, Subject second,
                                  Instant startTime, Instant endTime, double centerDistanceMeters) {
    }

    private record Phase(Instant startTime, Instant lastEmittedAt) {
    }

    private final Map<UUID, Subject> subjects = new ConcurrentHashMap<>();
    private final Map<CollisionDetector.Pair, Phase> phases = new ConcurrentHashMap<>();

    /**
     * 用一条新位置推进碰撞状态。
     *
     * @param subject            本条位置（调用方只在该 trackable 开启 calculate_collisions 时调用）
     * @param hysteresisMeters   分离迟滞（通常取 exit_tolerance）
     * @param collidingIntervalMs {@code colliding} 的重发间隔；{@code <= 0} 表示只在开始/结束时发
     * @return 需要投递的信号（可能为空）
     */
    public List<CollisionSignal> onPosition(Subject subject, Instant now,
                                            double hysteresisMeters, long collidingIntervalMs) {
        subjects.put(subject.trackableId(), subject);
        List<CollisionDetector.Footprint> footprints = subjects.values().stream()
                .map(CollisionTracker::footprint)
                .toList();
        List<CollisionDetector.Pair> current = CollisionDetector.overlappingPairs(footprints, hysteresisMeters);

        List<CollisionSignal> signals = new ArrayList<>();
        for (CollisionDetector.Pair pair : current) {
            Phase phase = phases.get(pair);
            Subject first = subjects.get(pair.first());
            Subject second = subjects.get(pair.second());
            double distance = centerDistance(first, second);
            if (phase == null) {
                phases.put(pair, new Phase(now, now));
                signals.add(new CollisionSignal(CollisionEventType.COLLISION_START, pair, first, second,
                        now, null, distance));
            } else if (collidingIntervalMs > 0
                    && now.toEpochMilli() - phase.lastEmittedAt().toEpochMilli() >= collidingIntervalMs) {
                phases.put(pair, new Phase(phase.startTime(), now));
                signals.add(new CollisionSignal(CollisionEventType.COLLIDING, pair, first, second,
                        phase.startTime(), now, distance));
            }
        }

        // 已分离（或某一边不再有位置）→ END
        for (Iterator<Map.Entry<CollisionDetector.Pair, Phase>> it = phases.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<CollisionDetector.Pair, Phase> entry = it.next();
            if (!current.contains(entry.getKey())) {
                it.remove();
                CollisionDetector.Pair pair = entry.getKey();
                Subject first = subjects.get(pair.first());
                Subject second = subjects.get(pair.second());
                signals.add(new CollisionSignal(CollisionEventType.COLLISION_END, pair, first, second,
                        entry.getValue().startTime(), now, centerDistance(first, second)));
            }
        }
        return signals;
    }

    /** 移除某 trackable 的全部状态（实体被删/关闭碰撞时调用），避免它继续参与碰撞。 */
    public void forget(UUID trackableId) {
        subjects.remove(trackableId);
        phases.keySet().removeIf(pair ->
                pair.first().equals(trackableId) || pair.second().equals(trackableId));
    }

    public void clear() {
        subjects.clear();
        phases.clear();
    }

    /** 供运维/单测观察：当前所有相位。 */
    public Map<String, String> snapshot() {
        Map<String, String> view = new LinkedHashMap<>();
        phases.forEach((pair, phase) -> view.put(pair.first() + "|" + pair.second(),
                phase.startTime() + "|" + phase.lastEmittedAt()));
        return view;
    }

    private static CollisionDetector.Footprint footprint(Subject subject) {
        return new CollisionDetector.Footprint(subject.trackableId(), subject.xMeters(), subject.yMeters(),
                subject.radiusMeters(), subject.floor());
    }

    private static double centerDistance(Subject a, Subject b) {
        if (a == null || b == null) {
            return Double.NaN;
        }
        return Math.hypot(a.xMeters() - b.xMeters(), a.yMeters() - b.yMeters());
    }
}
