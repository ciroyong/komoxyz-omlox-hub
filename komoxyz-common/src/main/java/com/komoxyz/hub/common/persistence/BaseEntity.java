package com.komoxyz.hub.common.persistence;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * PostgreSQL 侧实体的公共基类。
 *
 * <p><b>只适用于普通表</b>（如 {@code usage_daily}）。分区表（{@code location_history} 等）
 * 的复合主键 {@code (id, ts)} MyBatis-Plus 表达不了，那些表走手写 XML，不要继承本类。
 *
 * <p>时间字段一律 {@link OffsetDateTime}：{@code LocalDateTime} 会按 JVM 时区解释
 * {@code timestamptz}，在东八区会让跨月数据落到错误的分区里。
 */
public abstract class BaseEntity {

    /**
     * {@code IdType.INPUT}：主键由应用生成，不用自增也不用 MP 的雪花。
     * 注意 {@code MetaObjectHandler} 里要用 {@code setFieldValByName} 填它 ——
     * {@code strictInsertFill} 对 {@code @TableId} 无效（该注解没有 {@code fill} 属性），会静默跳过。
     */
    @TableId(value = "id", type = IdType.INPUT)
    private UUID id;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
