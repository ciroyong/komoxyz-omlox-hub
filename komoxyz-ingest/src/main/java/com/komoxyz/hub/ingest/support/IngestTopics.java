package com.komoxyz.hub.ingest.support;

/**
 * ingest 用到的 RocketMQ topic。
 *
 * <p><b>只能用下划线</b>：topic 名允许的字符集是 {@code ^[%|a-zA-Z0-9_-]+$}，
 * 带点号（{@code hub.location.normalized}）会在发送前抛
 * {@code MQClientException: The specified topic[...] contains illegal characters}。
 * 与 {@code EntityChangePublisher.TOPIC}、{@code docs/design-detailed.md} §11.1 保持一致。
 */
public final class IngestTopics {

    /** ingest → geofence / history / stream；顺序消息，key = provider_id。 */
    public static final String LOCATION_NORMALIZED = "hub_location_normalized";

    /** entity → ingest / geofence / stream；广播，用于失效本地快照。 */
    public static final String ENTITY_CHANGED = "hub_entity_changed";

    /** 各模块的失败消息，统一进这里等人工/告警处理。 */
    public static final String DLQ = "hub_dlq";

    private IngestTopics() {
    }
}
