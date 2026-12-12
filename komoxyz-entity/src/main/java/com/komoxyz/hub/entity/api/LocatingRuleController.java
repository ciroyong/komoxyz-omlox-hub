package com.komoxyz.hub.entity.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.rule.RuleSet;
import com.komoxyz.hub.entity.service.LocatingRuleSetService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 全局默认 {@code RuleSet}。线上形态是<b>裸数组</b>（{@code RuleSet} 已用 {@code @JsonValue} 压平），
 * 不是 {@code {"rules": [...]}}。
 *
 * <p>这里不叫 LocatingRuleController 而仍挂在 {@code /trackables} 下：规范路径就是这样，
 * 规则集是 trackable 择优的默认配置，不是独立资源。
 */
@RestController
@RequestMapping(ApiPaths.TRACKABLES + "/rules/locating")
public class LocatingRuleController {

    private final LocatingRuleSetService service;

    public LocatingRuleController(LocatingRuleSetService service) {
        this.service = service;
    }

    @GetMapping
    public RuleSet get() {
        return service.load();
    }

    @PutMapping
    public RuleSet put(@RequestBody RuleSet rules) {
        return service.save(rules);
    }
}
