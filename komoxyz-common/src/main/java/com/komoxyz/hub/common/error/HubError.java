package com.komoxyz.hub.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 规范 {@code Error} 模型。
 *
 * <p>规范里只有三个字段，没有自定义业务错误码表：{@code code} 就是 HTTP 状态码。
 * 所以不要另造 {@code ErrorCode} 枚举 —— 扩展字段会破坏标准客户端的解析。
 *
 * <pre>
 * { "type": "Not Found", "code": 404, "message": "zone 8f2c... does not exist" }
 * </pre>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HubError(String type, int code, String message) {

    public static HubError of(int code, String message) {
        return new HubError(reasonOf(code), code, message);
    }

    public static HubError notFound(String message) {
        return of(404, message);
    }

    public static HubError badRequest(String message) {
        return of(400, message);
    }

    public static HubError unprocessable(String message) {
        return of(422, message);
    }

    public static HubError conflict(String message) {
        return of(409, message);
    }

    public static HubError internal(String message) {
        return of(500, message);
    }

    /** RFC 9110 的 reason phrase。规范示例里 type 用的是这个文本。 */
    private static String reasonOf(int code) {
        return switch (code) {
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 409 -> "Conflict";
            case 415 -> "Unsupported Media Type";
            case 422 -> "Unprocessable Entity";
            case 429 -> "Too Many Requests";
            case 500 -> "Internal Server Error";
            case 503 -> "Service Unavailable";
            default -> "Error";
        };
    }
}
