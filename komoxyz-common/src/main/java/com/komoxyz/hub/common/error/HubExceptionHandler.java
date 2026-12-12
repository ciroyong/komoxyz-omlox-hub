package com.komoxyz.hub.common.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常出口：把内部异常翻译成规范 {@link HubError}。
 *
 * <p>为什么放在 common 却要限定 Servlet：网关是 WebFlux 环境，
 * 那里没有 {@code org.springframework.web.servlet.DispatcherServlet}，也不该有这层 MVC advice。
 *
 * <p><b>注册点是 {@code HubCommonAutoConfiguration}</b>，不靠组件扫描：各服务的启动类在
 * {@code com.komoxyz.hub.entity} 这类子包下，扫不到 {@code common.error}。
 * 漏注册的后果很隐蔽 —— 异常会被 Spring 的默认处理器接住，客户端拿到的是
 * {@code {"timestamp","status","error","path"}} 而不是规范的 {@link HubError}。
 */
@RestControllerAdvice
public class HubExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(HubExceptionHandler.class);

    @ExceptionHandler(HubException.class)
    public ResponseEntity<HubError> handleHubException(HubException ex) {
        // 4xx 是调用方的问题，不打栈；5xx 才有必要保留完整栈
        if (ex.status() >= 500) {
            log.error("hub exception: {}", ex.getMessage(), ex);
        } else {
            log.debug("hub exception: {} ({})", ex.getMessage(), ex.status());
        }
        return ResponseEntity.status(ex.status()).body(ex.error());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<HubError> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("validation failed");
        return ResponseEntity.badRequest().body(HubError.badRequest(message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<HubError> handleUnreadable(HttpMessageNotReadableException ex) {
        // 不把 Jackson 的内部路径回给客户端（可能泄露类名与字段结构）
        String detail = ex.getMostSpecificCause().getMessage();
        return ResponseEntity.badRequest().body(HubError.badRequest("malformed JSON: " + detail));
    }

    /**
     * 路径/查询参数类型错（最常见：{@code /zones/not-a-uuid}）。
     *
     * <p>必须显式映射：本类有 {@code Exception} 兜底，不映射就会把客户端的格式错误回成 500。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<HubError> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.badRequest()
                .body(HubError.badRequest(ex.getName() + ": invalid value '" + ex.getValue() + "'"));
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MissingRequestHeaderException.class})
    public ResponseEntity<HubError> handleMissingParameter(Exception ex) {
        return ResponseEntity.badRequest().body(HubError.badRequest(ex.getMessage()));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<HubError> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(HubError.of(405, ex.getMessage()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<HubError> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).body(HubError.of(415, ex.getMessage()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<HubError> handleNoHandler(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(HubError.notFound("no endpoint " + ex.getResourcePath()));
    }

    /**
     * 枚举 {@code from()} / record 紧凑构造器的校验失败。
     * 这些是"参数不合法"，应回 400 而不是 500。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<HubError> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(HubError.badRequest(ex.getMessage()));
    }

    /**
     * 兜底。
     *
     * <p>唯一键冲突（{@code DuplicateKeyException}）按类名识别而不是 import：
     * {@code spring-tx} 不在 common 的允许依赖里，为了一个 409 映射把它引进来
     * 会让 gateway 被动带上事务抽象。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<HubError> handleUnexpected(Exception ex) {
        if (ex.getClass().getName().startsWith("org.springframework.dao.DuplicateKey")) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(HubError.conflict("duplicate key"));
        }
        log.error("unhandled exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(HubError.internal("internal server error"));
    }
}
