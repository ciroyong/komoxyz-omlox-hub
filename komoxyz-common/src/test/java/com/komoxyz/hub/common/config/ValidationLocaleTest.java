package com.komoxyz.hub.common.config;

import com.komoxyz.hub.common.error.HubError;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.error.HubExceptionHandler;

import jakarta.validation.Configuration;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotNull;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.validation.ValidationConfigurationCustomizer;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 校验消息必须与宿主 locale 无关。
 *
 * <p>实测缺陷：PATCH 移除必填字段时，zh_CN 开发机返回
 * {@code {"code":400,"message":"type: 不能为null"}}，同一份代码在 en 容器里返回
 * {@code "type: must not be null"}。400 的 message 是客户端契约，不能随部署机器漂移。
 *
 * <p>这里手工装配一个与 {@code HubCommonAutoConfiguration#hubValidationLocaleCustomizer()}
 * 同源的 Validator，因为 common 不自带校验框架（hibernate-validator 是 provided），
 * 起不了完整 Spring 上下文。
 */
class ValidationLocaleTest {

    @Test
    void constraintMessageStaysEnglishUnderChineseDefaultLocale() {
        Locale original = Locale.getDefault();
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
        try {
            Set<ConstraintViolation<Sample>> violations = hubValidator().validate(new Sample(null));

            assertThat(violations).hasSize(1);
            ConstraintViolation<Sample> violation = violations.iterator().next();
            assertThat(violation.getMessage()).isEqualTo("must not be null");
            assertThat(violation.getPropertyPath().toString()).isEqualTo("type");
        } finally {
            Locale.setDefault(original);
        }
    }

    /** 端到端形状：400 体里的 message 就是上面那条英文消息，客户端拿到的语言也固定。 */
    @Test
    void badRequestBodyCarriesEnglishMessage() {
        Locale original = Locale.getDefault();
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
        try {
            ConstraintViolation<Sample> violation = hubValidator().validate(new Sample(null))
                    .iterator().next();

            HubException ex = HubException.badRequest(
                    violation.getPropertyPath() + ": " + violation.getMessage());
            HubError body = new HubExceptionHandler().handleHubException(ex).getBody();

            assertThat(body).isNotNull();
            assertThat(body.code()).isEqualTo(400);
            assertThat(body.message()).isEqualTo("type: must not be null");
        } finally {
            Locale.setDefault(original);
        }
    }

    /**
     * 复刻 Boot {@code ValidationAutoConfiguration#defaultValidator} 的装配方式：
     * 它正是重写 {@code postProcessConfiguration} 来套用所有 {@link ValidationConfigurationCustomizer}。
     */
    private static Validator hubValidator() {
        ValidationConfigurationCustomizer customizer =
                new HubCommonAutoConfiguration().hubValidationLocaleCustomizer();
        LocalValidatorFactoryBean factory = new LocalValidatorFactoryBean() {
            @Override
            protected void postProcessConfiguration(Configuration<?> configuration) {
                customizer.customize(configuration);
            }
        };
        factory.afterPropertiesSet();
        return factory.getValidator();
    }

    record Sample(@NotNull String type) {
    }
}
