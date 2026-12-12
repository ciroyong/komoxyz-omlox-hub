package com.komoxyz.hub.geofence.config;

import com.komoxyz.hub.geofence.domain.CollisionTracker;
import com.komoxyz.hub.geofence.domain.FenceIndex;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 装配点。
 *
 * <p>{@link FenceIndex} / {@link CollisionTracker} 刻意<b>不加</b> {@code @Component}：
 * 它们是有状态、无 IO 的纯领域对象，注册成 bean 只是为了让 {@code GeofenceService} 注入；
 * 单测里 {@code new} 一个就能跑，不需要 Spring 上下文。
 */
@Configuration
@EnableConfigurationProperties(GeofenceProperties.class)
public class GeofenceBeanConfig {

    @Bean
    public FenceIndex fenceIndex() {
        return new FenceIndex();
    }

    @Bean
    public CollisionTracker collisionTracker() {
        return new CollisionTracker();
    }

    @Bean
    public Clock clock() {
        // UTC：事件时间统一按瞬时处理，本地时区不参与任何判定
        return Clock.systemUTC();
    }
}
