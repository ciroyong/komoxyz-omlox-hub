package com.komoxyz.hub.history.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * {@code fence_event} 的一行。
 *
 * <p>{@code event_type} 存的是 <b>DB 的 CHECK 取值</b>（{@code ENTER}/{@code EXIT}），
 * 不是 omlox 的 wire 值（{@code region_entry}/{@code region_exit}）——
 * 转换在 {@code FenceEventRecordFactory} 里做一次，别让两种拼法扩散到 SQL。
 *
 * <p>事件消息本身<b>不带坐标</b>（{@code FenceEvent} 只有 provider/trackable/fence 与时间），
 * 所以 {@code lon}/{@code lat}/{@code z} 允许为空，落库时 {@code geom} 也是 null。
 * 想要"事件发生的位置"得回查 {@code location_history}，这里不臆造。
 */
public class FenceEventRecord {

    private UUID id;
    private OffsetDateTime ts;
    private UUID fenceId;
    private String eventType;
    private String providerId;
    private UUID trackableId;
    private String zoneId;
    private Double lon;
    private Double lat;
    private Double z;
    private Float distance;
    private Boolean inTolerance;
    private String edgeId;
    private String derivedFrom;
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

    public UUID getFenceId() {
        return fenceId;
    }

    public void setFenceId(UUID fenceId) {
        this.fenceId = fenceId;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getProviderId() {
        return providerId;
    }

    public void setProviderId(String providerId) {
        this.providerId = providerId;
    }

    public UUID getTrackableId() {
        return trackableId;
    }

    public void setTrackableId(UUID trackableId) {
        this.trackableId = trackableId;
    }

    public String getZoneId() {
        return zoneId;
    }

    public void setZoneId(String zoneId) {
        this.zoneId = zoneId;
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

    public Float getDistance() {
        return distance;
    }

    public void setDistance(Float distance) {
        this.distance = distance;
    }

    public Boolean getInTolerance() {
        return inTolerance;
    }

    public void setInTolerance(Boolean inTolerance) {
        this.inTolerance = inTolerance;
    }

    public String getEdgeId() {
        return edgeId;
    }

    public void setEdgeId(String edgeId) {
        this.edgeId = edgeId;
    }

    public String getDerivedFrom() {
        return derivedFrom;
    }

    public void setDerivedFrom(String derivedFrom) {
        this.derivedFrom = derivedFrom;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }

    public void setProperties(Map<String, Object> properties) {
        this.properties = properties;
    }
}
