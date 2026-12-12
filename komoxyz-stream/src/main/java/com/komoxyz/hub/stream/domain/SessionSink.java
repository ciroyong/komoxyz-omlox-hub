package com.komoxyz.hub.stream.domain;

/**
 * 按会话投递的出口。
 *
 * <p>领域层不持有 socket：广播逻辑要的是"把这个信封交给某会话"，
 * 至于它在内存 map 里、是不是 {@code ConcurrentWebSocketSessionDecorator}，
 * 是 api 层的事。有了这层接口，广播与投影可以在没有容器的情况下单测。
 */
public interface SessionSink {

    void send(String sessionId, WsEnvelope envelope);
}
