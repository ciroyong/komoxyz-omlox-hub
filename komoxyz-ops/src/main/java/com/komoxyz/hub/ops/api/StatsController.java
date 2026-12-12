package com.komoxyz.hub.ops.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.ops.Consumption;
import com.komoxyz.hub.ops.service.ConsumptionService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用量报表（规范 Statistics 组）。
 *
 * <p>三个端点全部读 {@code usage_daily} 汇总表，<b>不碰 {@code location_history}</b>。
 * 这是本模块最重要的性能红线：报表查询不能把几十亿行的分区表扫一遍。
 */
@RestController
@RequestMapping(ApiPaths.STATS)
public class StatsController {

    private final ConsumptionService service;

    public StatsController(ConsumptionService service) {
        this.service = service;
    }

    @GetMapping("/consumption/summary")
    public List<Consumption> summary() {
        return service.summary();
    }

    /** 规范返回单个对象（不是数组）：当日预览。 */
    @GetMapping("/consumption/current")
    public Consumption current() {
        return service.current();
    }

    @GetMapping("/consumption/{year}/{month}")
    public List<Consumption> month(@PathVariable int year, @PathVariable int month) {
        if (month < 1 || month > 12) {
            throw HubException.badRequest("month must be between 1 and 12, got " + month);
        }
        return service.month(year, month);
    }
}
