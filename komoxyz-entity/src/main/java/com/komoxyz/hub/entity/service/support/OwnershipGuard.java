package com.komoxyz.hub.entity.service.support;

import com.komoxyz.hub.common.error.HubException;

import org.springframework.stereotype.Component;

/**
 * ownership 与危险操作的权限判定。
 *
 * <p>为什么 403 而不是 404：规范对每个操作同时声明了 401/403/404，
 * 语义上"资源存在但不是你的"是 403。用 404 掩盖存在性会与规范行为不一致，
 * 且会让运维排查时误判为数据丢失。
 *
 * <p>本地调试（未接网关时 {@code X-Subject} 为空）不做 owner 校验，
 * 否则每个请求都要伪造身份头。上线由网关保证头一定存在。
 */
@Component
public class OwnershipGuard {

    public void requireOwner(Caller caller, String owner, String entityType, String id) {
        if (owner == null || caller == null || caller.subject() == null) {
            return;
        }
        if (!owner.equals(caller.subject())) {
            throw HubException.forbidden("not the owner of " + entityType + " " + id);
        }
    }

    /**
     * {@code DELETE /{entity}} 清空全表：规范没有"确认参数"，
     * 因此用角色 + 审计日志兜底，绝不私自加必填请求参数破坏标准客户端兼容。
     */
    public void requireAdmin(Caller caller, String entityType) {
        if (caller == null || !caller.isAdmin()) {
            throw HubException.forbidden("bulk delete of all " + entityType + "s requires X-Role: admin");
        }
    }
}
