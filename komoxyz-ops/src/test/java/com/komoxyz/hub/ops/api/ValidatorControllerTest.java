package com.komoxyz.hub.ops.api;

import com.komoxyz.hub.common.error.HubExceptionHandler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Validator 契约：text/plain 进，204 无 body 出；非法表达式是 400 + 规范 ErrorBody。
 *
 * <p>用 standaloneSetup 而不是 @WebMvcTest：这个端点没有任何依赖，
 * 起整个上下文只会让测试慢一个量级，还会引入 Nacos/Mongo 的自动配置。
 */
class ValidatorControllerTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ValidatorController())
                .setControllerAdvice(new HubExceptionHandler())
                .build();
    }

    @Test
    void validExpressionReturns204WithoutBody() throws Exception {
        mvc.perform(post("/api/v1/validator/rules/locating")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("accuracy < 0.5 && type == 'uwb'"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void invalidExpressionReturns400ErrorBody() throws Exception {
        mvc.perform(post("/api/v1/validator/rules/locating")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("accuracy << 1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.type").value("Bad Request"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    /** 规范字段名是 type；写 provider_type 必须 400 并明确提示正确字段名。 */
    @Test
    void providerTypeFieldNameIsRejectedWithHint() throws Exception {
        mvc.perform(post("/api/v1/validator/rules/locating")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("provider_type == 'uwb'"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("named 'type'")));
    }
}
