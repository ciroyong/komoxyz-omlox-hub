package com.komoxyz.hub.ops.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.rule.LocatingRuleCompiler;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * LocatingRule 表达式校验（规范 Validator 组）。
 *
 * <p>三个容易写错的点：
 * <ul>
 *   <li>请求体是 <b>{@code text/plain}</b>，不是 JSON —— 用 {@code @RequestBody String}</li>
 *   <li>成功是 <b>204 无 body</b>，不是 200</li>
 *   <li>字段名是 {@code type} 而不是 {@code provider_type}（规范 expression 只有 7 个字段）</li>
 * </ul>
 *
 * <p>{@code provider_type} 是外来写法里最常见的错误。编译器的报错已经列出全部合法字段，
 * 这里再补一句明确提示：只给"allowed: ... type ..."让人自己找，现场很容易看成
 * "type 也在列表里，为什么不行"。追加文案不再重复 allowed 列表，避免同一句错误里
 * 出现两遍字段清单。
 */
@RestController
@RequestMapping(ApiPaths.VALIDATOR)
public class ValidatorController {

    @PostMapping(value = "/rules/locating", consumes = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<Void> validate(@RequestBody String expression) {
        try {
            LocatingRuleCompiler.validate(expression);
        } catch (HubException e) {
            String message = e.getMessage();
            if (message != null && message.contains("provider_type")) {
                throw HubException.badRequest(
                        message + "; the Location field is named 'type', not 'provider_type'");
            }
            throw e;
        }
        return ResponseEntity.noContent().build();
    }
}
