package com.komoxyz.hub.stream.domain;

import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.location.Collision;
import com.komoxyz.hub.common.model.location.Location;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 订阅级过滤（服务端 8 项）。
 *
 * <p>两个最容易实现反的地方：
 * <ul>
 *   <li><b>{@code accuracy} 是上界，不是精确相等</b>。订阅 {@code accuracy=0.5} 的意思是
 *       "只要误差不超过 0.5m 的"。写成相等匹配时客户端会几乎收不到数据，
 *       而写反成"下界"则会收到最差的数据 —— 两种都不会报错。</li>
 *   <li><b>{@code crs} 不是过滤</b>，是投影参数（见 {@link CrsProjector}）；它在这里只做合法性校验。</li>
 * </ul>
 *
 * <p>另一条硬规则：<b>订了某个字段但这个消息没有该字段时，判为不匹配</b>，
 * 不能"缺少就放行"。否则 {@code zone_id} 过滤会把围栏事件/碰撞事件全放进去，
 * 客户端收到一堆自己明示不关心的东西。
 *
 * <p>多个值用逗号分隔（{@code provider_id=a,b,c}），大小写不敏感。
 */
public final class SubscriptionFilter {

    public static final String PARAM_PROVIDER_ID = "provider_id";
    public static final String PARAM_SOURCE = "source";
    public static final String PARAM_PROVIDER_TYPE = "provider_type";
    public static final String PARAM_ACCURACY = "accuracy";
    public static final String PARAM_FLOOR = "floor";
    public static final String PARAM_CRS = "crs";
    public static final String PARAM_ZONE_ID = "zone_id";
    public static final String PARAM_ID = "id";

    private SubscriptionFilter() {
    }

    /** 位置类消息（{@code locations} 与 {@code trackable_motions} 共用同一份过滤依据）。 */
    public static boolean accept(Subscription subscription, Location location, String trackableId, String zoneId) {
        Map<String, String> params = subscription.params();
        if (!matches(params.get(PARAM_PROVIDER_ID), location == null ? null : location.providerId())) {
            return false;
        }
        if (!matches(params.get(PARAM_SOURCE), location == null ? null : location.source())) {
            return false;
        }
        if (!matches(params.get(PARAM_PROVIDER_TYPE),
                location == null || location.providerType() == null ? null : location.providerType().wire())) {
            return false;
        }
        if (!withinAccuracy(params.get(PARAM_ACCURACY), location == null ? null : location.accuracy())) {
            return false;
        }
        if (!matches(params.get(PARAM_FLOOR),
                location == null || location.floor() == null ? null : location.floor().toString())) {
            return false;
        }
        if (!matches(params.get(PARAM_ZONE_ID), zoneId)) {
            return false;
        }
        return matches(params.get(PARAM_ID), trackableId);
    }

    /**
     * 围栏事件：能用的只有 {@code provider_id} 与 {@code id}（trackable）。
     *
     * <p>事件体里没有坐标、没有 source/zone/accuracy/floor —— 订了这些字段就不匹配，
     * 语义是"这个事件无法证明满足你的条件"，比默认放行安全。
     */
    public static boolean acceptFenceEvent(Subscription subscription, FenceEvent event) {
        if (event == null) {
            return false;
        }
        Map<String, String> params = subscription.params();
        if (!matches(params.get(PARAM_PROVIDER_ID), event.providerId())) {
            return false;
        }
        if (!hasOnlyLocationParams(params)) {
            return false;
        }
        String filterId = params.get(PARAM_ID);
        if (isBlank(filterId)) {
            return true;
        }
        if (matches(filterId, event.trackableId() == null ? null : event.trackableId().toString())) {
            return true;
        }
        List<java.util.UUID> trackables = event.trackables();
        if (trackables == null) {
            return false;
        }
        for (java.util.UUID trackable : trackables) {
            if (matches(filterId, trackable == null ? null : trackable.toString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 碰撞事件：能用的只有 {@code id}（任一方 trackable）与 {@code floor}（任一方楼层）。
     *
     * <p>{@code collisions} 有两个对象，"任一方命中"才算匹配 —— 只匹配第一个的话，
     * 站在 B 的视角订阅 {@code id=B} 会收不到以 A 为发起方的事件。
     */
    public static boolean acceptCollisionEvent(Subscription subscription, CollisionEvent event) {
        if (event == null || event.collisions() == null) {
            return false;
        }
        Map<String, String> params = subscription.params();
        if (!matches(params.get(PARAM_PROVIDER_ID), null)
                || !matches(params.get(PARAM_SOURCE), null)
                || !matches(params.get(PARAM_PROVIDER_TYPE), null)
                || !withinAccuracy(params.get(PARAM_ACCURACY), null)
                || !matches(params.get(PARAM_ZONE_ID), null)) {
            return false;
        }
        String filterId = params.get(PARAM_ID);
        String filterFloor = params.get(PARAM_FLOOR);
        for (Collision collision : event.collisions()) {
            if (collision == null) {
                continue;
            }
            boolean idOk = matches(filterId, collision.id());
            boolean floorOk = matches(filterFloor, collision.floor() == null ? null : collision.floor().toString());
            if (idOk && floorOk) {
                return true;
            }
        }
        return false;
    }

    /**
     * 订阅期校验：非法参数在 subscribe 时就回 error，不要留到广播期每帧都失败。
     *
     * @return 错误描述；合法时为空
     */
    public static Optional<String> validate(Map<String, String> params, CrsService crsService) {
        if (params == null || params.isEmpty()) {
            return Optional.empty();
        }
        String accuracy = params.get(PARAM_ACCURACY);
        if (!isBlank(accuracy) && !isNumber(accuracy)) {
            return Optional.of("accuracy must be a number, got: " + accuracy);
        }
        String floor = params.get(PARAM_FLOOR);
        if (!isBlank(floor) && !isIntegerList(floor)) {
            return Optional.of("floor must be an integer or a comma separated integer list, got: " + floor);
        }
        String crs = params.get(PARAM_CRS);
        if (!isBlank(crs) && !crsService.isSupported(crs)) {
            return Optional.of("unsupported crs: " + crs);
        }
        return Optional.empty();
    }

    /**
     * 事件类 topic 只认 {@code provider_id} / {@code id} / {@code floor} / {@code crs}；
     * 订了 {@code source} / {@code zone_id} / {@code accuracy} / {@code provider_type} 就是自相矛盾。
     */
    private static boolean hasOnlyLocationParams(Map<String, String> params) {
        return isBlank(params.get(PARAM_SOURCE))
                && isBlank(params.get(PARAM_ZONE_ID))
                && isBlank(params.get(PARAM_ACCURACY))
                && isBlank(params.get(PARAM_PROVIDER_TYPE));
    }

    /** 逗号分隔的候选值；未提供过滤 = 不限制（true）。 */
    private static boolean matches(String filter, String value) {
        if (isBlank(filter)) {
            return true;
        }
        if (value == null) {
            return false;
        }
        for (String candidate : filter.split(",")) {
            if (candidate.trim().equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }

    /** {@code accuracy} 是<b>上界</b>：订阅值 0.5 表示"0.5m 以内都要"。 */
    private static boolean withinAccuracy(String filter, Double accuracy) {
        if (isBlank(filter)) {
            return true;
        }
        if (accuracy == null) {
            return false;
        }
        try {
            return accuracy <= Double.parseDouble(filter.trim());
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isNumber(String value) {
        try {
            Double.parseDouble(value.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isIntegerList(String value) {
        for (String candidate : value.split(",")) {
            try {
                Integer.parseInt(candidate.trim());
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /** 便于日志里打印实际生效的过滤条件（大小写归一）。 */
    static String describe(Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            return "{}";
        }
        return params.toString().toLowerCase(Locale.ROOT);
    }
}
