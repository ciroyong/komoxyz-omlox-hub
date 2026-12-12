package com.komoxyz.hub.common.crs;

import com.komoxyz.hub.common.error.HubError;
import com.komoxyz.hub.common.error.HubException;

/**
 * 坐标变换专用异常，保留 {@link HubException} 的响应契约。
 *
 * <p>单独一个类型是为了在日志与监控里能一眼区分"投影库/标定问题"与普通业务异常；
 * 对外的 {@code code} / {@code message} 仍然走 {@link HubError}。
 */
public class CrsException extends HubException {

    public CrsException(HubError error) {
        super(error);
    }

    public CrsException(HubError error, Throwable cause) {
        super(error);
        initCause(cause);
    }

    public static CrsException unprocessable(String message) {
        return new CrsException(HubError.unprocessable(message));
    }

    public static CrsException unsupported(String crs) {
        return new CrsException(HubError.badRequest("unsupported crs: " + crs));
    }
}
