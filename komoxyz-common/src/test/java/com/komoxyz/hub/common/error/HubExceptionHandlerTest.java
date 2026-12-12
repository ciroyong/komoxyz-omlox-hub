package com.komoxyz.hub.common.error;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import org.springframework.dao.DuplicateKeyProbeException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常到规范 {@code Error} 的映射。
 *
 * <p>重点：{@code code} 就是 HTTP 状态码、{@code type} 是 reason phrase —— 不许出现
 * 自定义业务码；{@code IllegalArgumentException}（枚举 {@code from()} 与 record 紧凑构造器
 * 抛的）必须 400 而不是 500，否则客户端会以为是自己写错了而不是参数不合法。
 */
class HubExceptionHandlerTest {

    private final HubExceptionHandler handler = new HubExceptionHandler();

    @Test
    void hubExceptionKeepsItsStatusAndMessage() {
        ResponseEntity<HubError> response = handler.handleHubException(
                HubException.notFound("zone 8f2c does not exist"));

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(404);
        assertThat(response.getBody().type()).isEqualTo("Not Found");
        assertThat(response.getBody().message()).isEqualTo("zone 8f2c does not exist");
    }

    @Test
    void validationAndUnprocessableStatusesArePreserved() {
        assertThat(handler.handleHubException(HubException.badRequest("bad")).getStatusCode().value())
                .isEqualTo(400);
        assertThat(handler.handleHubException(HubException.conflict("conflict")).getStatusCode().value())
                .isEqualTo(409);
        assertThat(handler.handleHubException(HubException.forbidden("nope")).getStatusCode().value())
                .isEqualTo(403);

        ResponseEntity<HubError> unprocessable = handler.handleHubException(
                HubException.unprocessable("local coordinate requires a resolvable zone"));
        assertThat(unprocessable.getStatusCode().value()).isEqualTo(422);
        assertThat(unprocessable.getBody().type()).isEqualTo("Unprocessable Entity");
    }

    @Test
    void illegalArgumentBecomesBadRequest() {
        // 枚举 from() 与 record 紧凑构造器的校验失败走这里
        ResponseEntity<HubError> response = handler.handleIllegalArgument(
                new IllegalArgumentException("Zone.type must not be null"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().message()).contains("Zone.type");
    }

    @Test
    void duplicateKeyBecomesConflictWithoutDependingOnSpringTx() {
        ResponseEntity<HubError> response = handler.handleUnexpected(new DuplicateKeyProbeException());

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().type()).isEqualTo("Conflict");
    }

    @Test
    void unexpectedExceptionHidesInternals() {
        ResponseEntity<HubError> response = handler.handleUnexpected(
                new IllegalStateException("connection string user=postgres password=secret"));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().message()).isEqualTo("internal server error");
        // 堆栈与细节只进日志，不能回给客户端
        assertThat(response.getBody().message()).doesNotContain("password");
    }
}
