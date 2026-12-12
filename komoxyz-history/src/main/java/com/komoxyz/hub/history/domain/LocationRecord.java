package com.komoxyz.hub.history.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * {@code location_history} 的一行：写入与读出共用。
 *
 * <p><b>没有 {@code geometry} 字段</b>：写入走 {@code ST_MakePoint}，读出走
 * {@code ST_X/ST_Y/ST_Z} 拆成 {@code lon}/{@code lat}/{@code z} 三个 Double。
 * 直接映射 geometry 读到的是 EWKB 十六进制串（{@code 0101000080...}），不是坐标。
 *
 * <p>用可变 POJO 而不是 record：MyBatis 的参数解析按 {@code getId()} 这类访问器走，
 * record 的 {@code id()} 不在它的扫描范围内（{@code #{it.id}} 会解析失败）。
 *
 * <p>时间字段一律 {@link OffsetDateTime}：{@code LocalDateTime} 会按 JVM 时区解释
 * {@code timestamptz}，在东八区让跨月数据落到错误分区。
 */
public class LocationRecord {

    private UUID id;
    private OffsetDateTime ts;
    private OffsetDateTime tsSent;
    private String providerId;
    private String providerType;
    private UUID trackableId;
    private String zoneId;
    private String source;
    /** 经度（来自 {@code ST_X(geom)}）。 */
    private Double lon;
    /** 纬度（来自 {@code ST_Y(geom)}）。 */
    private Double lat;
    /** 高程（来自 {@code ST_Z(geom)}，未知为 0）。 */
    private Double z;
    private Double localX;
    private Double localY;
    private Double localZ;
    /** 上报时的原始 CRS（{@code local} / {@code EPSG:32632}）；geom 恒为 4326。 */
    private String crs;
    private Float accuracy;
    private Float speed;
    private Float course;
    private Integer floor;
    private String elevationRef;
    private Float trueHeading;
    private Float magneticHeading;
    private Float headingAccuracy;
    private Map<String, Object> properties;
    private OffsetDateTime ingestedAt;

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

    public OffsetDateTime getTsSent() {
        return tsSent;
    }

    public void setTsSent(OffsetDateTime tsSent) {
        this.tsSent = tsSent;
    }

    public String getProviderId() {
        return providerId;
    }

    public void setProviderId(String providerId) {
        this.providerId = providerId;
    }

    public String getProviderType() {
        return providerType;
    }

    public void setProviderType(String providerType) {
        this.providerType = providerType;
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

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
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

    public Double getLocalX() {
        return localX;
    }

    public void setLocalX(Double localX) {
        this.localX = localX;
    }

    public Double getLocalY() {
        return localY;
    }

    public void setLocalY(Double localY) {
        this.localY = localY;
    }

    public Double getLocalZ() {
        return localZ;
    }

    public void setLocalZ(Double localZ) {
        this.localZ = localZ;
    }

    public String getCrs() {
        return crs;
    }

    public void setCrs(String crs) {
        this.crs = crs;
    }

    public Float getAccuracy() {
        return accuracy;
    }

    public void setAccuracy(Float accuracy) {
        this.accuracy = accuracy;
    }

    public Float getSpeed() {
        return speed;
    }

    public void setSpeed(Float speed) {
        this.speed = speed;
    }

    public Float getCourse() {
        return course;
    }

    public void setCourse(Float course) {
        this.course = course;
    }

    public Integer getFloor() {
        return floor;
    }

    public void setFloor(Integer floor) {
        this.floor = floor;
    }

    public String getElevationRef() {
        return elevationRef;
    }

    public void setElevationRef(String elevationRef) {
        this.elevationRef = elevationRef;
    }

    public Float getTrueHeading() {
        return trueHeading;
    }

    public void setTrueHeading(Float trueHeading) {
        this.trueHeading = trueHeading;
    }

    public Float getMagneticHeading() {
        return magneticHeading;
    }

    public void setMagneticHeading(Float magneticHeading) {
        this.magneticHeading = magneticHeading;
    }

    public Float getHeadingAccuracy() {
        return headingAccuracy;
    }

    public void setHeadingAccuracy(Float headingAccuracy) {
        this.headingAccuracy = headingAccuracy;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }

    public void setProperties(Map<String, Object> properties) {
        this.properties = properties;
    }

    public OffsetDateTime getIngestedAt() {
        return ingestedAt;
    }

    public void setIngestedAt(OffsetDateTime ingestedAt) {
        this.ingestedAt = ingestedAt;
    }
}
