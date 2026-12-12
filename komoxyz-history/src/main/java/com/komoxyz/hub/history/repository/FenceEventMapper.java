package com.komoxyz.hub.history.repository;

import com.komoxyz.hub.history.domain.FenceEventRecord;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * {@code fence_event} 的写入。
 *
 * <p>与 {@code location_history} 同一套幂等策略：确定性 id + {@code ON CONFLICT (id, ts)}。
 * 事件同样只追加、不更新，所以没有 {@code select}/{@code update}。
 */
@Mapper
public interface FenceEventMapper {

    int batchInsert(@Param("list") List<FenceEventRecord> records);
}
