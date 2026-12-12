package com.komoxyz.hub.common.error;

/**
 * 业务异常的唯一出口。
 *
 * <p>为什么不像常见项目那样造 {@code ErrorCode} 枚举：omlox 的 {@code Error} 里
 * {@code code} 就是 HTTP 状态码，{@code type} 是 reason phrase。再造一层业务码
 * 会让响应偏离规范，标准客户端解析失败。
 *
 * <p>Controller 里不要 {@code try-catch} 后手拼 {@code ResponseEntity}，
 * 统一由 {@code HubExceptionHandler} 转换。
 */
public class HubException extends RuntimeException {

    private final transient HubError error;

    public HubException(HubError error) {
        super(error.message());
        this.error = error;
    }

    public static HubException notFound(String message) {
        return new HubException(HubError.notFound(message));
    }

    public static HubException badRequest(String message) {
        return new HubException(HubError.badRequest(message));
    }

    public static HubException forbidden(String message) {
        return new HubException(HubError.of(403, message));
    }

    public static HubException conflict(String message) {
        return new HubException(HubError.conflict(message));
    }

    public static HubException unprocessable(String message) {
        return new HubException(HubError.unprocessable(message));
    }

    /**
     * 500 只用于"我们自己的 bug／依赖异常"，不要用它表达客户端问题。
     * 消息会回给客户端，因此不能包含内部细节（堆栈、连接串）。
     */
    public static HubException internal(String message) {
        return new HubException(HubError.internal(message));
    }

    public HubError error() {
        return error;
    }

    public int status() {
        return error.code();
    }
}
