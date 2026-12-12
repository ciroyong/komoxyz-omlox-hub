package com.komoxyz.hub.common.testsupport;

import com.komoxyz.hub.common.enums.TransformationType;
import com.komoxyz.hub.common.enums.ZoneType;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;

import java.util.List;
import java.util.UUID;

/**
 * 测试用 Zone 构造器。
 *
 * <p>Zone 有 27 个字段，测试里逐个 new 会让用例失焦；这里只暴露与变换相关的参数，
 * 其余字段保持 null（与"客户端未提供"语义一致）。
 */
public final class TestZones {

    private TestZones() {
    }

    public static Zone zone(TransformationType type, List<double[]> gcp, Point position, Double radius) {
        return new Zone(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                null, position, radius, gcp,
                null, null, ZoneType.UWB, type,
                null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    public static Zone benchmark(String projection, double[] origin, double eastingAngle,
                                 double meridianConvergence, double scaleFactor) {
        return new Zone(
                UUID.fromString("00000000-0000-0000-0000-000000000002"),
                null, null, null, null,
                null, null, ZoneType.UWB, TransformationType.BENCHMARK,
                null, null, null, null, null, null, null, null,
                null,
                eastingAngle, meridianConvergence, scaleFactor,
                Point.of(origin[0], origin[1]), projection, null, null, null, null);
    }
}
