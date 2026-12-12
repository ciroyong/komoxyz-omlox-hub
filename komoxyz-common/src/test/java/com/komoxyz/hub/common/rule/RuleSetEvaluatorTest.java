package com.komoxyz.hub.common.rule;

import com.komoxyz.hub.common.model.rule.LocatingRule;
import com.komoxyz.hub.common.model.rule.RuleSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 择优语义：priority 降序、首条命中即停、都不命中返回 null。
 *
 * <p>必须验证「首条命中即停」而不是「取精度最高」：如果实现改成遍历全部取最优，
 * 那么 priority 字段就失去意义，租户的规则顺序会被静默忽略。
 */
class RuleSetEvaluatorTest {

    @BeforeEach
    void clearCache() {
        RuleSetEvaluator.clearCache();
        LocatingRuleCompiler.clearCache();
    }

    private static RuleSet threeRules() {
        return RuleSet.of(List.of(
                new LocatingRule("accuracy < 100", 1),
                new LocatingRule("accuracy < 10", 10),
                new LocatingRule("accuracy < 50", 5)));
    }

    private static LocationContext accuracy(double value) {
        return new LocationContext(value, null, null, null, null, null, 0);
    }

    @Test
    void highestPriorityMatchWins() {
        // 三条都命中：必须返回 priority=10，而不是声明顺序第一条
        assertThat(RuleSetEvaluator.firstMatch(threeRules(), accuracy(5)).priority()).isEqualTo(10);
    }

    @Test
    void evaluationStopsAtFirstMatchInPriorityOrder() {
        // accuracy=30：10 条件不命中，5 命中，1 命中 —— 返回 5
        assertThat(RuleSetEvaluator.firstMatch(threeRules(), accuracy(30)).priority()).isEqualTo(5);
    }

    @Test
    void noMatchReturnsNull() {
        assertThat(RuleSetEvaluator.firstMatch(threeRules(), accuracy(500))).isNull();
    }

    @Test
    void samePriorityKeepsDeclarationOrder() {
        RuleSet rules = RuleSet.of(List.of(
                new LocatingRule("accuracy < 100", 3),
                new LocatingRule("accuracy < 200", 3)));

        assertThat(RuleSetEvaluator.firstMatch(rules, accuracy(5)).expression()).isEqualTo("accuracy < 100");
    }

    @Test
    void emptyOrNullInputsAreSafe() {
        assertThat(RuleSetEvaluator.firstMatch(new RuleSet(List.of()), accuracy(1))).isNull();
        assertThat(RuleSetEvaluator.firstMatch(null, accuracy(1))).isNull();
        assertThat(RuleSetEvaluator.firstMatch(threeRules(), null)).isNull();
    }
}
