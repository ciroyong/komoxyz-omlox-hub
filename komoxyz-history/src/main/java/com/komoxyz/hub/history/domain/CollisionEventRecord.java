package com.komoxyz.hub.history.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * {@code collision_event} 的一行。
 *
 * <p>{@code event_type} 存 DB 的 CHECK 取值（{@code START}/{@code COLLIDING}/{@code END}），
 * 不是 wire 值（{@code collision_start}…）—— 转换在 {@code CollisionEventRecordFactory} 里做一次。
 *
 * <p>{@code trackable_a} 必须字典序小于 {@code trackable_b}（DDL 的 {@code ck_collision_pair}）：
 * 同一对对象只应有一条记录，A-B 与 B-A 是同一件事。排序在工厂里完成，SQL 不重复排序逻辑。
 *
 * <p>{@code lon}/{@code lat}/{@code z} 是两方位置的中点，双方都带 position 时才有值；
 * 缺一方就不臆造碰撞点，{@code geom} 落 null。
 */
public class CollisionEventRecord {

    private UUID id;
    private OffsetDateTime ts;
    private String eventType;
    private UUID trackableA;
    private UUID trackableB;
    private Float distance;
    private Double lon;
    private Double lat;
    private Double z;
    private Map<String, Object> properties;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public OffsetDateTime getTs() {
        return ts;
    }

    public void setTs(OffsetDateTime ts) {
        this.ts = ts;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public UUID getTrackableA() {
        return trackableA;
    }

    public void setTrackableA(UUID trackableA) {
        this.trackableA = trackableA;
    }

    public UUID getTrackableB() {
        return trackableB;
    }

    public void setTrackableB(UUID trackableB) {
        this.trackableB = trackableB;
    }

    public Float getDistance() {
        return distance;
    }

    public void setDistance(Float distance) {
        this.distance = distance;
    }

    public Double getLon() {
        return lon;
    }

    public void setLon(Double lon) {
        this.lon = lon;
    }

    public Double getLat() {
        return lat;
    }

    public void setLat(Double lat) {
        this.lat = lat;
    }

    public Double getZ() {
        return z;
    }

    public void setZ(Double z) {
        this.z = z;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }

    public void setProperties(Map<String, Object> properties) {
        this.properties = properties;
    }
}
