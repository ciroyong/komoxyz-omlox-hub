package com.komoxyz.hub.history.repository;

import com.komoxyz.hub.history.domain.CollisionEventRecord;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * {@code collision_event} 的写入（全部手写 XML）。
 *
 * <p>只有写：碰撞事件目前没有对外查询端点，等有需求再加读路径
 * （读路径同样必须带 {@code ts} 范围，否则全分区扫描）。
 *
 * <p>主键冲突即重复投递：{@code ON CONFLICT DO NOTHING} 让重投变成幂等，
 * 与 {@code fence_event} 的处理一致。
 */
@Mapper
public interface CollisionEventMapper {

    int batchInsert(@Param("list") List<CollisionEventRecord> records);
}
