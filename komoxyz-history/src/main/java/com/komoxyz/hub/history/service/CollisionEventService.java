package com.komoxyz.hub.history.service;

import com.komoxyz.hub.history.domain.CollisionEventRecord;
import com.komoxyz.hub.history.repository.CollisionEventMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 碰撞事件落库。
 *
 * <p>独立 {@code BatchBuffer} 的理由同围栏事件：碰撞量比位置低两个数量级，
 * 合入位置队列会等到攒满 500 条才落库。
 *
 * <p>与其他两类事件一样只追加：{@code ON CONFLICT (id, ts) DO NOTHING} 让重投幂等。
 */
@Service
public class CollisionEventService {

    private final CollisionEventMapper mapper;

    public CollisionEventService(CollisionEventMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(rollbackFor = Exception.class, timeout = 15)
    public int insertBatch(List<CollisionEventRecord> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        return mapper.batchInsert(records);
    }
}
