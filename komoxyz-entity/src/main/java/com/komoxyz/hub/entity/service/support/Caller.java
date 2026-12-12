package com.komoxyz.hub.entity.service.support;

/**
 * 调用方身份，由网关验完 JWT 后通过 {@code X-Subject} / {@code X-Role} 头透传。
 *
 * <p>业务模块<b>不再解一次 token</b>：两处解析必然出现"网关认为已认证、
 * 服务认为没认证"这类只在一侧复现的故障。
 *
 * @param subject 资源 owner 的比对依据；未接网关的本地调试可为 null
 * @param role    {@code admin} 才允许执行"清空全表"这类危险操作
 */
public record Caller(String subject, String role) {

    public static final Caller ANONYMOUS = new Caller(null, null);

    public boolean isAdmin() {
        return role != null && role.equalsIgnoreCase("admin");
    }

    public static Caller of(String subject, String role) {
        return new Caller(subject, role);
    }
}
