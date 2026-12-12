package com.komoxyz.hub.ingest;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 位置接入服务入口。
 *
 * <p>四条接入路径（REST {@code PUT /api/v1/providers/{id}/location}、MQTT、WS、RPC）最终汇入同一条管线：
 * 解析 CRS → 解析 zone → 幂等 → 仿射/接近/基准变换 → LocatingRule 择优 → 落最新位置 → 投递
 * {@code hub_location_normalized}。
 *
 * <p><b>不做融合。</b>加权平均、卡尔曼、滑窗属于上游定位引擎，hub 只按 priority 择优。
 */
@SpringBootApplication
public class IngestApplication {

    public static void main(String[] args) {
        SpringApplication.run(IngestApplication.class, args);
    }
}
