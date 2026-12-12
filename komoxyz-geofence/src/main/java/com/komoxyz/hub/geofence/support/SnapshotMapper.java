package com.komoxyz.hub.geofence.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.bson.Document;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Mongo 文档 → 规范 record 的只读转换。
 *
 * <p>与 ingest 的 {@code SnapshotMapper} 是同一份逻辑（不能复用：模块间单向依赖，
 * geofence 不能依赖 komoxyz-ingest）。行为必须一致：<b>先剥掉存储层元字段</b>
 * 再转 Jackson，否则 {@code createdAt}/{@code owner} 会被当成未知属性。
 */
@Component
public class SnapshotMapper {

    /** 存储层元字段：规范模型里没有这些名字。 */
    private static final List<String> META_FIELDS = List.of("_id", "version", "owner", "createdAt", "updatedAt");

    private final ObjectMapper mapper;

    public SnapshotMapper(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public <T> T toModel(Document document, Class<T> type) {
        if (document == null) {
            throw new IllegalArgumentException("cannot map a null document to " + type.getSimpleName());
        }
        Document copy = Document.parse(document.toJson());
        META_FIELDS.forEach(copy::remove);
        try {
            return mapper.treeToValue(mapper.valueToTree(copy), type);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            // 一条脏围栏不该让整个索引重建失败：调用方把这条围栏跳过即可
            throw new IllegalArgumentException(
                    "stored " + type.getSimpleName() + " does not match the canonical model: " + e.getMessage(), e);
        }
    }
}
