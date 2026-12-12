package com.komoxyz.hub.entity.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.komoxyz.hub.common.error.HubException;

import org.bson.Document;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 规范 record ↔ Mongo {@code Document} 的转换。
 *
 * <p><b>为什么用规范 JSON 作为存储形态</b>：T03 明确禁止让 Spring Data 直接映射 record
 * （record 无 setter、还要额外加 {@code version}/{@code owner}）。既然必须手写一层，
 * 就选"存 API 形态的 JSON"，好处是：
 * <ul>
 *   <li>PATCH 的 path 与客户端看到的字段完全一致（{@code /properties/vendor} 就是同一层）</li>
 *   <li>枚举天然存 wire 值，不会出现 {@code BLE_AOA} 这种只有 Java 认识的常量名</li>
 *   <li>未建模字段原样带回，不丢数据</li>
 * </ul>
 *
 * <p>元字段（{@code version}/{@code createdAt}/{@code updatedAt}）由仓储层单独写入，
 * 且必须是 <b>BSON 原生类型</b>（int32 / date）：{@code deploy/mongo-init.js} 的
 * {@code $jsonSchema} 校验器就是这么声明的，用字符串或 long 会被 Mongo 直接拒绝
 * （{@code WriteError 121 Document failed validation}）。
 *
 * <p>模型内的业务时间字段（如 {@code measurement_timestamp}）仍按 ISO 8601 字符串落库：
 * entity 侧不做时间范围查询（历史序列在 PG），字符串更不容易在驱动/时区之间失真。
 */
@Component
public class CanonicalDocumentMapper {

    /** 存储层元字段，回读模型前必须剥掉；PATCH 也不允许改它们。 */
    private static final List<String> META_FIELDS = List.of("_id", "version", "owner", "createdAt", "updatedAt");

    private final ObjectMapper mapper;

    public CanonicalDocumentMapper(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public Document toDocument(Object model) {
        try {
            return Document.parse(mapper.writeValueAsString(model));
        } catch (JsonProcessingException e) {
            throw HubException.internal("failed to serialize " + model.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    public <T> T toModel(Document document, Class<T> type) {
        Document copy = Document.parse(document.toJson());
        META_FIELDS.forEach(copy::remove);
        try {
            return mapper.treeToValue(mapper.valueToTree(copy), type);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw HubException.unprocessable(
                    "stored document does not match " + type.getSimpleName() + ": " + e.getMessage());
        }
    }

    /**
     * 把 id 写进模型。
     *
     * <p>用 JsonNode 改写而不是逐个 {@code new Zone(27 个参数, ...)}：
     * 27 个字段里 20 多个是 null 的构造调用是纯粹的错误来源。
     */
    public <T> T withId(T model, String id, Class<T> type) {
        JsonNode node = mapper.valueToTree(model);
        if (!(node instanceof ObjectNode object)) {
            throw HubException.internal("cannot assign id to " + type.getSimpleName());
        }
        object.put("id", id);
        return mapper.convertValue(object, type);
    }

    /**
     * 改写单个字段（如把 {@code Fence.zone_id} 强制成路径里的 zone）。
     *
     * <p>字段名用 wire 名（{@code zone_id}），因为存储/序列化形态就是 wire 形态。
     */
    public <T> T withField(T model, String wireField, Object value, Class<T> type) {
        JsonNode node = mapper.valueToTree(model);
        if (!(node instanceof ObjectNode object)) {
            throw HubException.internal("cannot rewrite " + wireField + " on " + type.getSimpleName());
        }
        object.set(wireField, mapper.valueToTree(value));
        return mapper.convertValue(object, type);
    }
}
