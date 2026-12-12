package com.komoxyz.hub.common.persistence;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import org.apache.ibatis.reflection.MetaObject;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * MyBatis-Plus 的字段自动填充：{@code id} / {@code createdAt} / {@code updatedAt}。
 *
 * <p><b>主键必须用 {@code setFieldValByName}。</b>{@code strictInsertFill} 只认带
 * {@code FieldFill} 的 {@code @TableField}，而 {@code @TableId} 没有 {@code fill} 属性，
 * 用 strict 版会静默跳过 —— 结果是插入成功但主键为 null。
 *
 * <p>时间统一用 UTC 的 {@link OffsetDateTime}：{@code LocalDateTime} 会按 JVM 时区解释
 * {@code timestamptz}，在东八区让跨月数据落到错误分区。
 *
 * <p>不加 {@code @Component}：由 {@code HubCommonAutoConfiguration} 按需注册，
 * 避免各业务模块的包扫描范围决定它是否生效。
 */
public class HubMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        if (getFieldValByName("id", metaObject) == null) {
            setFieldValByName("id", UUID.randomUUID(), metaObject);
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        setFieldValByName("createdAt", now, metaObject);
        setFieldValByName("updatedAt", now, metaObject);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        setFieldValByName("updatedAt", OffsetDateTime.now(ZoneOffset.UTC), metaObject);
    }
}
