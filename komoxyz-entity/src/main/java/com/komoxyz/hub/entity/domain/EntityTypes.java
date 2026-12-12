package com.komoxyz.hub.entity.domain;

import com.komoxyz.hub.common.enums.TransformationType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Anchor;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.entity.Zone;

import java.util.List;

/**
 * 五个实体的类型描述与单实体语义校验。
 *
 * <p>规范与 Bean Validation 的分工：{@code @NotNull}/{@code @Size} 这类"字段本身不合法"
 * 由 Bean Validation 报 400；"字段之间的组合不合法"（proximity 带 GCP、local 围栏没有 zone）
 * 属于 422，在这里实现。
 */
public final class EntityTypes {

    private EntityTypes() {
    }

    public static final EntityType<Zone> ZONE = new EntityType<>(
            "zone", "zone", Zone.class,
            zone -> zone.id() == null ? null : zone.id().toString(),
            EntityTypes::checkZone);

    public static final EntityType<Trackable> TRACKABLE = new EntityType<>(
            "trackable", "trackable", Trackable.class,
            trackable -> trackable.id() == null ? null : trackable.id().toString(),
            trackable -> {
            });

    public static final EntityType<LocationProvider> PROVIDER = new EntityType<>(
            "provider", "provider", LocationProvider.class,
            LocationProvider::id,
            provider -> {
            });

    public static final EntityType<Fence> FENCE = new EntityType<>(
            "fence", "fence", Fence.class,
            fence -> fence.id() == null ? null : fence.id().toString(),
            EntityTypes::checkFence);

    public static final EntityType<Anchor> ANCHOR = new EntityType<>(
            "anchor", "anchor", Anchor.class,
            Anchor::id,
            anchor -> {
            });

    public static final List<EntityType<?>> ALL = List.of(ZONE, TRACKABLE, PROVIDER, FENCE, ANCHOR);

    private static void checkZone(Zone zone) {
        if (zone.radius() != null && zone.radius() <= 0) {
            throw HubException.unprocessable("zone radius MUST be > 0");
        }
        boolean hasControlPoints = zone.groundControlPoints() != null && !zone.groundControlPoints().isEmpty();
        if (zone.transformationType() == TransformationType.PROXIMITY && hasControlPoints) {
            // 规范原文：proximity 与 gcp 互斥。默默留下会得到一个"两套数学同时生效"的 zone
            throw HubException.unprocessable("proximity zone MUST NOT carry ground_control_points");
        }
    }

    private static void checkFence(Fence fence) {
        if (fence.radius() != null && fence.radius() <= 0) {
            throw HubException.unprocessable("fence radius MUST be > 0");
        }
        boolean local = "local".equalsIgnoreCase(fence.effectiveCrs());
        if (local && fence.zoneId() == null) {
            // 缺省 crs 是 local，此时没有 zone 就无从变换，落库后就是一条永远算不出的围栏
            throw HubException.unprocessable("fence with local coordinates MUST reference zone_id");
        }
    }
}
