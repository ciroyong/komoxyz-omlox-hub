package com.komoxyz.hub.history.repository;

import com.komoxyz.hub.history.domain.LocationRecord;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * {@code location_history} 的读写（全部手写 XML，见 {@code mapper/LocationHistoryMapper.xml}）。
 *
 * <p>不用 MP 的 {@code BaseMapper}：这张表是月分区 + 复合主键 {@code (id, ts)}，
 * 且写入需要 {@code ST_MakePoint}/{@code ON CONFLICT}，标准 CRUD 一个都用不上。
 *
 * <p><b>所有查询都带 {@code ts} 范围</b>：{@code from}/{@code to} 不是可选参数，
 * 缺省窗口由 {@code HistoryQuery} 在进入这里之前就填好。
 */
@Mapper
public interface LocationHistoryMapper {

    int batchInsert(@Param("list") List<LocationRecord> records);

    /** 某个 trackable 的历史序列（ts 倒序）。 */
    List<LocationRecord> selectByTrackable(@Param("trackableId") UUID trackableId,
                                           @Param("from") OffsetDateTime from,
                                           @Param("to") OffsetDateTime to,
                                           @Param("limit") int limit);

    /**
     * 围栏内每个 provider 的最新位置。
     *
     * @param wkt 多边形围栏（WGS84）；为 null 时使用 {@code lon/lat/radius} 的圆形围栏
     */
    List<LocationRecord> selectLatestInFenceByProvider(@Param("wkt") String wkt,
                                                       @Param("lon") Double lon,
                                                       @Param("lat") Double lat,
                                                       @Param("radius") Double radius,
                                                       @Param("from") OffsetDateTime from,
                                                       @Param("to") OffsetDateTime to,
                                                       @Param("limit") int limit);

    /** 围栏内每个 trackable 的最新位置（用于拼 {@code TrackableMotion}）。 */
    List<LocationRecord> selectLatestInFenceByTrackable(@Param("wkt") String wkt,
                                                        @Param("lon") Double lon,
                                                        @Param("lat") Double lat,
                                                        @Param("radius") Double radius,
                                                        @Param("from") OffsetDateTime from,
                                                        @Param("to") OffsetDateTime to,
                                                        @Param("limit") int limit);
}
