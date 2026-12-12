package com.komoxyz.hub.common.crs;

import com.komoxyz.hub.common.error.HubException;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 放行的 CRS 白名单。
 *
 * <p>为什么需要白名单：{@code crs} 直接来自请求体，不做限制时
 * proj4j 会按任意 EPSG 去加载参数集，既是稳定性风险（未知投影抛异常/加载慢），
 * 也是攻击面。生产应按租户实际用到的 CRS 收紧。
 */
public final class CrsWhitelist {

    /** 统一用大写作为内部键：EPSG 标识与 local 都大小写不敏感。 */
    public static final String LOCAL = "LOCAL";
    public static final String WGS84 = "EPSG:4326";

    private static final Set<String> DEFAULTS = Set.of(LOCAL, WGS84, "EPSG:3857", "EPSG:32632");

    private final Set<String> allowed;

    public CrsWhitelist(Set<String> configured) {
        Set<String> merged = new LinkedHashSet<>();
        (configured == null ? DEFAULTS : configured).forEach(c -> merged.add(normalize(c)));
        this.allowed = Set.copyOf(merged);
    }

    public static CrsWhitelist defaults() {
        return new CrsWhitelist(DEFAULTS);
    }

    public boolean allow(String crs) {
        return crs != null && allowed.contains(normalize(crs));
    }

    /** 不在白名单抛 400：这是"参数不合法"，不是"语义不可处理"。 */
    public String require(String crs) {
        String normalized = normalize(crs);
        if (!allowed.contains(normalized)) {
            throw HubException.badRequest("crs not allowed: " + crs);
        }
        return normalized;
    }

    public Set<String> allowed() {
        return allowed;
    }

    /** EPSG 标识大小写不敏感（{@code epsg:4326} 与 {@code EPSG:4326} 等价），local 亦然。 */
    private static String normalize(String crs) {
        if (crs == null) {
            return LOCAL;
        }
        String trimmed = crs.trim();
        if (trimmed.isEmpty()) {
            return LOCAL;
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }
}
