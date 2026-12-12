package com.komoxyz.hub.ingest.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.error.HubException;

import org.bson.Document;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Mongo 文档 → 规范 record 的只读转换。
 *
 * <p>为什么不复用 entity 模块的 {@code CanonicalDocumentMapper}：模块间是单向依赖
 * （common ← 各服务），ingest 不能依赖 komoxyz-entity。这里是它的一小部分只读复制，
 * 行为必须保持一致：先剥掉元字段再转，否则 {@code createdAt} 这类字段会被当成未知属性。
 */
@Component
public class SnapshotMapper {

    /** 存储层元字段：规范模型里没有这些名字，留着会让 Jackson 解析失败或带出脏字段。 */
    private static final List<String> META_FIELDS = List.of("_id", "version", "owner", "createdAt", "updatedAt");

    private final ObjectMapper mapper;

    public SnapshotMapper(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public <T> T toModel(Document document, Class<T> type) {
        if (document == null) {
            throw HubException.internal("cannot map a null document to " + type.getSimpleName());
        }
        Document copy = Document.parse(document.toJson());
        META_FIELDS.forEach(copy::remove);
        try {
            return mapper.treeToValue(mapper.valueToTree(copy), type);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            // 脏数据不该让整条上报 500：调用方按"这个实体读不出来"处理更安全
            throw HubException.unprocessable(
                    "stored " + type.getSimpleName() + " does not match the canonical model: " + e.getMessage());
        }
    }
}
