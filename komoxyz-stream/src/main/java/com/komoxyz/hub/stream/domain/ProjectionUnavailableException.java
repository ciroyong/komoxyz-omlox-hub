package com.komoxyz.hub.stream.domain;

/**
 * 某个订阅当前这一帧<b>投不出来</b>（不是整个广播失败）。
 *
 * <p>唯一来源：订阅要 {@code local} 坐标，但这条消息解析不出 zone（{@code source} 未标定）。
 * 此时只能跳过这一个订阅并发 error —— 既不能悄悄发 wgs84 的值冒充 local，
 * 也不能因为一个订阅的条件不满足就中断其他订阅。
 */
public class ProjectionUnavailableException extends RuntimeException {

    public ProjectionUnavailableException(String message) {
        super(message);
    }
}
