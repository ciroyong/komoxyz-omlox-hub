package com.komoxyz.hub.entity.service.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.komoxyz.hub.common.enums.JsonPatchOp;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.patch.JsonPatch;

import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

/**
 * 在内存文档上应用 JSON Patch（RFC 6902 的 add / remove / replace 三个子集）。
 *
 * <p><b>为什么自己写而不用 jsonpatch 库</b>：规范只允许三个 op，且路径规则
 * 与 BSON 文档结构强相关（数字段表示数组下标）。第三方库会把 {@code test}/{@code move}
 * 一并放行，还会在 path 不存在时静默跳过 —— 后者最危险：客户端以为改成功了，库里没变。
 *
 * <p>错误映射（T03 §4.2）：
 * <ul>
 *   <li>语法/path 非法 → 400</li>
 *   <li>remove/replace 指向不存在的 path → 400（不静默）</li>
 *   <li>改 {@code id} / {@code version} / {@code owner} 等元字段 → 400</li>
 * </ul>
 *
 * <p>本类不做业务校验：patch 后的文档要由 Service 重新转换成模型再跑一遍完整校验。
 */
public final class PatchApplier {

    /** 元字段：patch 一律拒绝，否则乐观锁与 ownership 会被绕过。 */
    private static final List<String> PROTECTED_FIELDS =
            List.of("id", "_id", "version", "owner", "createdAt", "updatedAt");

    private PatchApplier() {
    }

    /**
     * @param source  读出库的原始文档，<b>不会被修改</b>
     * @param patches 前端提交的 patch 数组
     * @return 修改后的副本
     */
    public static Document apply(Document source, List<JsonPatch> patches) {
        if (source == null) {
            throw HubException.badRequest("document is required");
        }
        if (patches == null || patches.isEmpty()) {
            throw HubException.badRequest("patch list must not be empty");
        }
        // 深拷贝：Document 的构造器是浅拷贝，嵌套对象仍会共享引用
        Document target = Document.parse(source.toJson());
        for (JsonPatch patch : patches) {
            applyOne(target, patch);
        }
        return target;
    }

    private static void applyOne(Document target, JsonPatch patch) {
        if (patch == null || patch.op() == null) {
            throw HubException.badRequest("patch op is required");
        }
        List<String> tokens = parsePath(patch.path());
        JsonPatchOp op = patch.op();
        switch (op) {
            case ADD -> add(target, tokens, patch.value());
            case REMOVE -> remove(target, tokens);
            case REPLACE -> replace(target, tokens, patch.value());
        }
    }

    /** RFC 6901：先切分，再反转义（顺序不能反，否则 {@code ~01} 会被二次转义）。 */
    private static List<String> parsePath(String path) {
        if (path == null || path.isEmpty()) {
            throw HubException.badRequest("patch path must not be empty");
        }
        if (!path.startsWith("/")) {
            throw HubException.badRequest("patch path must start with '/': " + path);
        }
        String[] segments = path.substring(1).split("/", -1);
        List<String> tokens = new ArrayList<>(segments.length);
        for (String segment : segments) {
            if (segment.isEmpty()) {
                throw HubException.badRequest("patch path contains an empty segment: " + path);
            }
            tokens.add(segment.replace("~1", "/").replace("~0", "~"));
        }
        if (PROTECTED_FIELDS.contains(tokens.get(0))) {
            throw HubException.badRequest("patch on '" + tokens.get(0) + "' is not allowed");
        }
        return tokens;
    }

    private static void add(Document target, List<String> tokens, JsonNode value) {
        Object parent = parentOf(target, tokens);
        String token = last(tokens);
        Object bson = toBson(value);
        if (parent instanceof Document document) {
            // RFC 6902：object 上 add 已存在的 key 是覆盖
            document.put(token, bson);
            return;
        }
        if (parent instanceof List<?>) {
            List<Object> array = asArray(parent, tokens);
            if ("-".equals(token)) {
                array.add(bson);
                return;
            }
            array.add(arrayIndex(token, array.size(), true, tokens), bson);
            return;
        }
        throw HubException.badRequest("patch path traverses a non-container: " + join(tokens));
    }

    private static void remove(Document target, List<String> tokens) {
        Object parent = parentOf(target, tokens);
        String token = last(tokens);
        if (parent instanceof Document document) {
            if (!document.containsKey(token)) {
                throw HubException.badRequest("patch path does not exist: " + join(tokens));
            }
            document.remove(token);
            return;
        }
        if (parent instanceof List<?>) {
            List<Object> array = asArray(parent, tokens);
            array.remove(arrayIndex(token, array.size(), false, tokens));
            return;
        }
        throw HubException.badRequest("patch path traverses a non-container: " + join(tokens));
    }

    private static void replace(Document target, List<String> tokens, JsonNode value) {
        Object parent = parentOf(target, tokens);
        String token = last(tokens);
        Object bson = toBson(value);
        if (parent instanceof Document document) {
            if (!document.containsKey(token)) {
                throw HubException.badRequest("patch path does not exist: " + join(tokens));
            }
            document.put(token, bson);
            return;
        }
        if (parent instanceof List<?>) {
            List<Object> array = asArray(parent, tokens);
            array.set(arrayIndex(token, array.size(), false, tokens), bson);
            return;
        }
        throw HubException.badRequest("patch path traverses a non-container: " + join(tokens));
    }

    /** 走到 path 的父容器；中间层缺失或不是容器一律 400（不自动建中间对象）。 */
    private static Object parentOf(Document target, List<String> tokens) {
        Object current = target;
        for (int i = 0; i < tokens.size() - 1; i++) {
            current = child(current, tokens.get(i), tokens);
        }
        return current;
    }

    private static Object child(Object container, String token, List<String> tokens) {
        if (container instanceof Document document) {
            if (!document.containsKey(token)) {
                throw HubException.badRequest("patch path does not exist: " + join(tokens));
            }
            return document.get(token);
        }
        if (container instanceof List<?>) {
            List<Object> array = asArray(container, tokens);
            return array.get(arrayIndex(token, array.size(), false, tokens));
        }
        throw HubException.badRequest("patch path traverses a non-container: " + join(tokens));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asArray(Object value, List<String> tokens) {
        if (value instanceof List<?> list) {
            return (List<Object>) list;
        }
        throw HubException.badRequest("patch path expects an array: " + join(tokens));
    }

    /**
     * @param allowEnd add 允许 index == size（等价于追加），replace/remove 不允许
     */
    private static int arrayIndex(String token, int size, boolean allowEnd, List<String> tokens) {
        if (token.isEmpty() || !token.chars().allMatch(Character::isDigit)) {
            throw HubException.badRequest("patch array index expected at: " + join(tokens));
        }
        int index;
        try {
            index = Integer.parseInt(token);
        } catch (NumberFormatException e) {
            throw HubException.badRequest("patch array index out of range at: " + join(tokens));
        }
        int max = allowEnd ? size : size - 1;
        if (index < 0 || index > max) {
            throw HubException.badRequest("patch array index out of range at: " + join(tokens));
        }
        return index;
    }

    /** JSON 类型必须原样落到 BSON，否则 {@code replace /floor 3} 会变成字符串 "3"。 */
    private static Object toBson(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isInt()) {
            return node.intValue();
        }
        if (node.isLong()) {
            return node.longValue();
        }
        if (node.isNumber()) {
            return node.doubleValue();
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isTextual()) {
            return node.textValue();
        }
        if (node.isObject()) {
            Document document = new Document();
            node.fields().forEachRemaining(entry -> document.put(entry.getKey(), toBson(entry.getValue())));
            return document;
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>(node.size());
            node.forEach(element -> list.add(toBson(element)));
            return list;
        }
        return node.asText();
    }

    private static String last(List<String> tokens) {
        return tokens.get(tokens.size() - 1);
    }

    private static String join(List<String> tokens) {
        return "/" + String.join("/", tokens);
    }
}
