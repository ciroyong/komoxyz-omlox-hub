package com.komoxyz.hub.history.service;

import com.komoxyz.hub.history.domain.FenceEventRecord;
import com.komoxyz.hub.history.repository.FenceEventMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 围栏事件落库。
 *
 * <p>与位置写入拆成两个 {@code BatchBuffer}：事件量比位置低两个数量级，
 * 混在一个队列里会被位置淹没（低流量时事件要等位置攒够 500 条才落库）。
 */
@Service
public class FenceEventService {

    private final FenceEventMapper mapper;

    public FenceEventService(FenceEventMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(rollbackFor = Exception.class, timeout = 15)
    public int insertBatch(List<FenceEventRecord> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        return mapper.batchInsert(records);
    }
}
