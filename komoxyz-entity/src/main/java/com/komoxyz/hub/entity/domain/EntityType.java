package com.komoxyz.hub.entity.domain;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 一类实体的存储元信息：集合名、广播用的类型名、模型类型、主键读取方式、单实体语义校验。
 *
 * <p>为什么要这层抽象：5 个实体的 CRUD / PATCH / CAS / 广播流程完全相同，
 * 差异只有"集合名"和"几条语义规则"。把差异集中在这里，通用流程就不会有 5 份副本。
 *
 * @param collection  Mongo 集合名（单数，与规范路径一致）
 * @param entityType  广播消息里的 {@code entityType}
 * @param semantics   单实体语义校验（枚举约束、互斥字段），失败抛 {@code HubException}
 */
public record EntityType<T>(
        String collection,
        String entityType,
        Class<T> modelClass,
        Function<T, String> idExtractor,
        Consumer<T> semantics) {

    /** 模型里的 id 可能是 null（POST 未提供，由服务端生成 UUID）。 */
    public String idOf(T model) {
        return idExtractor.apply(model);
    }

    public void checkSemantics(T model) {
        semantics.accept(model);
    }
}
