package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Polygon;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.index.strtree.STRtree;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 围栏空间索引：先包围盒粗筛，再交给 {@link GeometryJudge} 精确判定。
 *
 * <p><b>为什么必须索引</b>：每条位置都要和所有围栏比一次，千级围栏 × 千级位置/秒
 * 直接烧满 CPU。STRtree 把"这条位置可能落在哪些围栏附近"压到个位数。
 *
 * <p><b>为什么按 frame + floor 分桶</b>：
 * <ul>
 *   <li>local 坐标是<b>每个 zone 各自一套</b>，把 A 区的 local 围栏和 B 区的 local 点放进
 *       同一棵树，包围盒会互相污染，粗筛结果毫无意义；所以 frame 键是 {@code local:{zoneId}}。</li>
 *   <li>EPSG:4326 是度，local 是米，两种单位不能混在同一棵树里（外扩 5 米 vs 5 度）。</li>
 *   <li>楼层分桶是任务卡的要求；无楼层的围栏进 {@code ANY_FLOOR} 桶，对所有楼层可见。</li>
 * </ul>
 *
 * <p><b>重建是全量的</b>：围栏千级，全量重建 &lt; 10ms；增量维护要处理"删了哪个环"
 * 这类问题，收益远小于风险。
 */
public final class FenceIndex {

    /** 无楼层围栏的桶键。用 MIN_VALUE 而不是 null，省掉一层判空。 */
    private static final int ANY_FLOOR = Integer.MIN_VALUE;

    /** 1 度 ≈ 111.32km。把"米"外扩换算成度外扩时用。 */
    private static final double METERS_PER_DEGREE = 111_320.0;

    private volatile Map<String, Map<Integer, STRtree>> trees = Map.of();
    private volatile Map<UUID, Fence> byId = Map.of();

    /**
     * 全量重建。
     *
     * <p>{@code synchronized}：重建期间不能有查询看到半棵树。查询侧读的是 volatile 快照，
     * 重建完成后一次性替换，读路径无锁。
     */
    public synchronized void rebuild(List<Fence> fences) {
        Map<String, Map<Integer, STRtree>> building = new HashMap<>();
        Map<UUID, Fence> ids = new HashMap<>(Math.max(16, fences.size() * 2));
        for (Fence fence : fences) {
            if (fence == null || fence.id() == null || fence.region() == null) {
                continue;
            }
            String frame = frameKeyOf(fence);
            if (frame == null) {
                // local 围栏没有 zone：无处安放，静默跳过（落库前已被 entity 校验拦住）
                continue;
            }
            int floorBucket = fence.floor() == null ? ANY_FLOOR : fence.floor();
            STRtree tree = building
                    .computeIfAbsent(frame, key -> new HashMap<>())
                    .computeIfAbsent(floorBucket, key -> new STRtree());
            tree.insert(envelopeOf(fence), fence);
            ids.put(fence.id(), fence);
        }
        building.values().forEach(byFloor -> byFloor.values().forEach(STRtree::build));
        this.trees = building;
        this.byId = ids;
    }

    public boolean isEmpty() {
        return byId.isEmpty();
    }

    public int size() {
        return byId.size();
    }

    public Optional<Fence> find(UUID fenceId) {
        return Optional.ofNullable(byId.get(fenceId));
    }

    /**
     * 粗筛：返回该 frame + floor 下包围盒命中的围栏。
     *
     * @param frameKey      {@link #frameKeyOf} 的结果，必须与查询点同坐标系
     * @param floor         上报楼层；{@code null} 表示位置没带楼层，此时查该 frame 的所有桶
     * @param marginMeters  外扩（米）：容差来自 provider/trackable 时可能超出围栏自身包围盒
     * @return <b>可变</b>列表。调用方 {@code GeofenceService.evaluateFrame} 会把「已跟踪但粗筛
     *         未命中」的围栏 add 进来；返回 {@code List.of()} 会在该路径抛
     *         {@code UnsupportedOperationException}，帧消息随之无限重投。
     */
    public List<Fence> candidates(String frameKey, Integer floor, double x, double y, double marginMeters) {
        Map<Integer, STRtree> byFloor = trees.get(frameKey);
        if (byFloor == null || byFloor.isEmpty()) {
            return new ArrayList<>();
        }
        double margin = Math.max(marginMeters, 0d);
        // 外扩要按各向异性换算：经纬度下「1 米」在经度方向是 1/(111320·cos(lat)) 度，
        // 在纬度方向是 1/111320 度。用同一个因子会让经度方向的粗筛范围偏小，
        // 恰好卡在容差边缘的围栏会被静默漏掉（那就是一条 ENTER/EXIT 丢失）。
        double marginX = margin * unitsPerMeterX(frameKey, y);
        double marginY = margin * unitsPerMeterY(frameKey);
        Envelope query = new Envelope(x - marginX, x + marginX, y - marginY, y + marginY);
        Set<Fence> found = new LinkedHashSet<>();
        for (Map.Entry<Integer, STRtree> entry : byFloor.entrySet()) {
            if (floor != null && entry.getKey() != ANY_FLOOR && !entry.getKey().equals(floor)) {
                continue;
            }
            for (Object hit : entry.getValue().query(query)) {
                found.add((Fence) hit);
            }
        }
        return new ArrayList<>(found);
    }

    /**
     * 围栏所属坐标系桶：local 围栏按 zone 分桶，其余按 CRS 字符串分桶。
     *
     * <p>local 围栏没有 {@code zone_id} 时返回 {@code null}：模型层（entity 的语义校验）
     * 已经禁止这种围栏落库，这里再挡一次，避免它混进任何桶里产生跨 zone 误判。
     */
    public static String frameKeyOf(Fence fence) {
        if ("local".equalsIgnoreCase(fence.effectiveCrs())) {
            return fence.zoneId() == null ? null : "local:" + fence.zoneId();
        }
        return "crs:" + fence.effectiveCrs().toUpperCase(Locale.ROOT);
    }

    /** 查询点所在坐标系桶：local 位置必须带 zone，且与围栏 zone 相同。 */
    public static String frameKeyOf(String zoneId, String crs) {
        if (crs == null || crs.isBlank() || "local".equalsIgnoreCase(crs)) {
            return zoneId == null ? null : "local:" + zoneId;
        }
        return "crs:" + crs.toUpperCase(Locale.ROOT);
    }

    private static double unitsPerMeterX(String frameKey, double atLatitude) {
        if (frameKey.startsWith("local:")) {
            return 1d;
        }
        return 1d / (METERS_PER_DEGREE * Math.cos(Math.toRadians(atLatitude)));
    }

    private static double unitsPerMeterY(String frameKey) {
        return frameKey.startsWith("local:") ? 1d : 1d / METERS_PER_DEGREE;
    }

    /** 建造时把围栏自身的容差也算进包围盒，否则"在容差区里"的点会被粗筛漏掉。 */
    private static Envelope envelopeOf(Fence fence) {
        Envelope envelope = rawEnvelope(fence);
        double paddingMeters = Math.max(
                fence.exitTolerance() == null ? 0d : Math.max(fence.exitTolerance(), 0d),
                fence.entryTolerance() == null ? 0d : Math.max(fence.entryTolerance(), 0d));
        if (paddingMeters <= 0d) {
            return envelope;
        }
        String frameKey = frameKeyOf(fence);
        if (frameKey == null) {
            return envelope;
        }
        double centerY = (envelope.getMinY() + envelope.getMaxY()) / 2;
        double padX = paddingMeters * unitsPerMeterX(frameKey, centerY);
        double padY = paddingMeters * unitsPerMeterY(frameKey);
        return new Envelope(envelope.getMinX() - padX, envelope.getMaxX() + padX,
                envelope.getMinY() - padY, envelope.getMaxY() + padY);
    }

    /**
     * 裸包围盒，单位与 frame 一致。
     *
     * <p>圆形围栏的 {@code radius} 是<b>米</b>（与 {@code GeometryJudge} 一致），
     * 经纬度 frame 必须换算成度，否则半径 10m 的圆会被建成 ±10° 的包围盒（1100km）。
     */
    private static Envelope rawEnvelope(Fence fence) {
        FenceRegion region = fence.region();
        String frameKey = frameKeyOf(fence);
        if (region instanceof FenceRegion.PointRegion pointRegion) {
            double centerX = pointRegion.point().x();
            double centerY = pointRegion.point().y();
            double radiusMeters = fence.radius() == null ? 0d : Math.abs(fence.radius());
            if (frameKey == null) {
                return new Envelope(centerX - radiusMeters, centerX + radiusMeters,
                        centerY - radiusMeters, centerY + radiusMeters);
            }
            double radiusX = radiusMeters * unitsPerMeterX(frameKey, centerY);
            double radiusY = radiusMeters * unitsPerMeterY(frameKey);
            return new Envelope(centerX - radiusX, centerX + radiusX, centerY - radiusY, centerY + radiusY);
        }
        Polygon polygon = ((FenceRegion.PolygonRegion) region).polygon();
        Envelope envelope = new Envelope();
        for (double[][] ring : polygon.coordinates()) {
            for (double[] vertex : ring) {
                envelope.expandToInclude(vertex[0], vertex[1]);
            }
        }
        return envelope;
    }
}
