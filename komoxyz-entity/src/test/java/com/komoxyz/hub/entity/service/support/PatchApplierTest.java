package com.komoxyz.hub.entity.service.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.enums.JsonPatchOp;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.patch.JsonPatch;

import org.bson.Document;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link PatchApplier} 的行为锁定。
 *
 * <p>T03 §8 要求覆盖「3 种 op × 多类目标 + 非法 path」。这里按 <b>op</b> 分组，
 * 每组同时验证「正常改写」与「必须拒绝」两类，重点是不允许静默跳过：
 * 客户端提交了 patch 但库里没变，是最难排查的一类事故。
 */
class PatchApplierTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static Document sample() {
        return Document.parse("""
                {
                  "id": "11111111-1111-1111-1111-111111111111",
                  "version": 3,
                  "name": "zone-a",
                  "floor": 2,
                  "tags": ["a", "b"],
                  "location": {"latitude": 48.1, "longitude": 11.5}
                }
                """);
    }

    private static JsonNode json(String raw) {
        try {
            return MAPPER.readTree(raw);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonPatch add(String path, String value) {
        return new JsonPatch(JsonPatchOp.ADD, path, json(value));
    }

    private static JsonPatch remove(String path) {
        return new JsonPatch(JsonPatchOp.REMOVE, path, null);
    }

    private static JsonPatch replace(String path, String value) {
        return new JsonPatch(JsonPatchOp.REPLACE, path, json(value));
    }

    private static void assertBadRequest(Runnable action, String expectedFragment) {
        assertThatThrownBy(action::run)
                .isInstanceOf(HubException.class)
                .hasMessageContaining(expectedFragment);
        // 400 而不是 500：这类错误应由 HubExceptionHandler 原样回给客户端
        try {
            action.run();
        } catch (HubException ex) {
            assertThat(ex.status()).isEqualTo(400);
        }
    }

    @Nested
    @DisplayName("add")
    class Add {

        @Test
        @DisplayName("对象上 add 已存在的 key 是覆盖，不是拒绝")
        void addExistingKeyOverwrites() {
            Document patched = PatchApplier.apply(sample(), List.of(add("/name", "\"zone-b\"")));
            assertThat(patched.getString("name")).isEqualTo("zone-b");
        }

        @Test
        @DisplayName("对象上 add 新 key")
        void addNewKey() {
            Document patched = PatchApplier.apply(sample(), List.of(add("/description", "\"north wing\"")));
            assertThat(patched.getString("description")).isEqualTo("north wing");
        }

        @Test
        @DisplayName("数组末尾 '-' 追加")
        void addAppendToArray() {
            Document patched = PatchApplier.apply(sample(), List.of(add("/tags/-", "\"c\"")));
            assertThat(patched.getList("tags", String.class)).containsExactly("a", "b", "c");
        }

        @Test
        @DisplayName("数组指定下标插入，后续元素后移")
        void addInsertsAtIndex() {
            Document patched = PatchApplier.apply(sample(), List.of(add("/tags/1", "\"x\"")));
            assertThat(patched.getList("tags", String.class)).containsExactly("a", "x", "b");
        }

        @Test
        @DisplayName("数组下标 == size 等价追加（RFC 6902 允许）")
        void addAtSizeAppends() {
            Document patched = PatchApplier.apply(sample(), List.of(add("/tags/2", "\"z\"")));
            assertThat(patched.getList("tags", String.class)).containsExactly("a", "b", "z");
        }

        @Test
        @DisplayName("嵌套文档新建字段")
        void addNestedField() {
            Document patched = PatchApplier.apply(sample(), List.of(add("/location/altitude", "512")));
            Document location = patched.get("location", Document.class);
            assertThat(location.getInteger("altitude")).isEqualTo(512);
        }

        @Test
        @DisplayName("中间层不存在 → 400，不自动建中间对象")
        void addRejectsMissingParent() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(add("/a/b", "1"))),
                    "does not exist");
        }

        @Test
        @DisplayName("中间层是标量 → 400")
        void addRejectsScalarParent() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(add("/name/x", "1"))),
                    "non-container");
        }
    }

    @Nested
    @DisplayName("remove")
    class Remove {

        @Test
        @DisplayName("删除对象字段")
        void removeField() {
            Document patched = PatchApplier.apply(sample(), List.of(remove("/floor")));
            assertThat(patched).doesNotContainKey("floor");
        }

        @Test
        @DisplayName("删除数组元素，后续元素前移")
        void removeArrayElement() {
            Document patched = PatchApplier.apply(sample(), List.of(remove("/tags/0")));
            assertThat(patched.getList("tags", String.class)).containsExactly("b");
        }

        @Test
        @DisplayName("删不存在的字段 → 400（静默成功最危险）")
        void removeMissingFieldRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(remove("/nope"))),
                    "does not exist");
        }

        @Test
        @DisplayName("下标越界 → 400")
        void removeOutOfRangeRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(remove("/tags/5"))),
                    "out of range");
        }

        @Test
        @DisplayName("数组下标不是数字 → 400")
        void removeNonNumericIndexRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(remove("/tags/first"))),
                    "index expected");
        }
    }

    @Nested
    @DisplayName("replace")
    class Replace {

        @Test
        @DisplayName("数值保持数值类型，不降级成字符串")
        void replaceKeepsNumericType() {
            Document patched = PatchApplier.apply(sample(), List.of(replace("/floor", "3")));
            assertThat(patched.get("floor")).isInstanceOf(Integer.class);
            assertThat(patched.getInteger("floor")).isEqualTo(3);
        }

        @Test
        @DisplayName("布尔与 null 保持类型")
        void replaceKeepsBooleanAndNull() {
            Document patched = PatchApplier.apply(sample(),
                    List.of(replace("/floor", "true"), replace("/location/latitude", "null")));
            assertThat(patched.getBoolean("floor")).isTrue();
            assertThat(patched.get("location", Document.class))
                    .containsEntry("latitude", null)
                    .containsKey("longitude");
        }

        @Test
        @DisplayName("替换数组元素")
        void replaceArrayElement() {
            Document patched = PatchApplier.apply(sample(), List.of(replace("/tags/1", "\"B\"")));
            assertThat(patched.getList("tags", String.class)).containsExactly("a", "B");
        }

        @Test
        @DisplayName("替换不存在的字段 → 400（replace 不是 upsert）")
        void replaceMissingFieldRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(replace("/nope", "1"))),
                    "does not exist");
        }

        @Test
        @DisplayName("替换整数下标越界 → 400")
        void replaceOutOfRangeRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(replace("/tags/2", "\"c\""))),
                    "out of range");
        }

        @Test
        @DisplayName("对象整体替换成新文档")
        void replaceWholeObject() {
            Document patched = PatchApplier.apply(sample(),
                    List.of(replace("/location", "{\"latitude\":0.0,\"longitude\":0.0}")));
            Document location = patched.get("location", Document.class);
            assertThat(location.getDouble("latitude")).isEqualTo(0.0);
        }
    }

    @Nested
    @DisplayName("path 与请求本身的校验")
    class PathValidation {

        @Test
        @DisplayName("修改 id → 400（否则可绕过乐观锁与 ownership）")
        void protectedIdRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(replace("/id", "\"x\""))),
                    "not allowed");
        }

        @Test
        @DisplayName("修改 version → 400")
        void protectedVersionRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(replace("/version", "99"))),
                    "not allowed");
        }

        @Test
        @DisplayName("修改嵌套层的 owner 不受保护，只有顶层元字段受限")
        void nestedOwnerAllowed() {
            Document source = Document.parse("{\"meta\":{\"owner\":\"a\"}}");
            Document patched = PatchApplier.apply(source, List.of(replace("/meta/owner", "\"b\"")));
            assertThat(patched.get("meta", Document.class).getString("owner")).isEqualTo("b");
        }

        @Test
        @DisplayName("path 为空 → 400")
        void emptyPathRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(replace("", "1"))),
                    "must not be empty");
        }

        @Test
        @DisplayName("path 不以 '/' 开头 → 400")
        void relativePathRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(replace("name", "\"x\""))),
                    "must start with '/'");
        }

        @Test
        @DisplayName("'/' 产生空段 → 400")
        void rootOnlyPathRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(replace("/", "1"))),
                    "empty segment");
        }

        @Test
        @DisplayName("连续 '//' 产生空段 → 400")
        void doubleSlashRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of(replace("/tags//0", "\"x\""))),
                    "empty segment");
        }

        @Test
        @DisplayName("~1 还原为 '/'，~0 还原为 '~'")
        void jsonPointerEscapesDecoded() {
            Document source = Document.parse("{\"a/b\":1,\"c~d\":2}");
            Document patched = PatchApplier.apply(source,
                    List.of(replace("/a~1b", "10"), replace("/c~0d", "20")));
            assertThat(patched.getInteger("a/b")).isEqualTo(10);
            assertThat(patched.getInteger("c~d")).isEqualTo(20);
        }

        @Test
        @DisplayName("空 patch 列表 → 400，而不是原样返回")
        void emptyPatchListRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(), List.of()), "must not be empty");
        }

        @Test
        @DisplayName("op 为 null → 400")
        void nullOpRejected() {
            assertBadRequest(() -> PatchApplier.apply(sample(),
                    List.of(new JsonPatch(null, "/name", json("\"x\"")))), "op is required");
        }

        @Test
        @DisplayName("source 不被修改：patch 在副本上进行")
        void sourceIsNotMutated() {
            Document source = sample();
            PatchApplier.apply(source, List.of(replace("/name", "\"changed\""), remove("/floor")));
            assertThat(source.getString("name")).isEqualTo("zone-a");
            assertThat(source).containsKey("floor");
        }
    }
}
