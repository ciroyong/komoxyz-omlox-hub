package com.komoxyz.hub.common.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.komoxyz.hub.common.error.HubExceptionHandler;
import com.komoxyz.hub.common.persistence.HubMetaObjectHandler;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.boot.autoconfigure.validation.ValidationConfigurationCustomizer;
import org.springframework.context.annotation.Bean;

/**
 * common 的自动配置。
 *
 * <p>为什么用 {@code AutoConfiguration.imports} 而不是让各模块扫描 {@code com.komoxyz.hub.common}：
 * 各服务启动类在 {@code com.komoxyz.hub.entity} 这样的子包下，默认只扫自己的包；
 * 把扫描范围放大到 {@code com.komoxyz.hub} 会让 A 模块意外扫到 B 模块的 Bean。
 * 自动配置是精确的按需加载。
 */
@AutoConfiguration
@ConditionalOnClass(name = "com.fasterxml.jackson.databind.ObjectMapper")
public class HubCommonAutoConfiguration {

    /**
     * 全局 Jackson 约定，对齐 omlox 规范：
     * <ul>
     *   <li>字段名 {@code snake_case}（{@code zone_id} / {@code provider_id} / {@code created_at}）</li>
     *   <li>null 字段不输出 —— 规范里大量可选字段，序列化 null 会造成歧义</li>
     *   <li>未知字段不报错 —— 给新版客户端向前兼容的余地</li>
     * </ul>
     *
     * <p>actuator 端点用独立 ObjectMapper（{@code management.endpoints.jackson.isolated-object-mapper}
     * 默认开启），不受这里影响。
     */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer hubJacksonCustomizer() {
        return builder -> builder
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .serializationInclusion(JsonInclude.Include.NON_NULL)
                .featuresToDisable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    /**
     * 统一异常出口。必须在这里注册：{@code common.error} 不在各服务的组件扫描范围内，
     * 不注册的话异常会落到 Spring 默认处理器，错误体退化成
     * {@code {"timestamp","status","error","path"}}，`HubException` 的 400/403/404/409/422 全丢失。
     *
     * <p>条件挂在工厂方法上而不是类上：WebFlux 的 gateway 没有 DispatcherServlet，
     * 在那里注册 MVC advice 会在启动期报错。
     */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(name = "org.springframework.web.servlet.DispatcherServlet")
    @ConditionalOnMissingBean
    public HubExceptionHandler hubExceptionHandler() {
        return new HubExceptionHandler();
    }

    /**
     * 校验消息固定英文，不随宿主 locale 漂移。
     *
     * <p>Hibernate Validator 的默认消息取自 JVM 默认 locale：同一份代码在 zh_CN 开发机上
     * 返回 {@code "type: 不能为null"}，在 en 容器里返回 {@code "type: must not be null"}。
     * 而 400 的 message 是客户端契约的一部分（日志、告警、前端提示都直接引用），
     * 不能因为部署机器的 locale 变化而更换语言。
     *
     * <p>用 Boot 3.2+ 的 {@link ValidationConfigurationCustomizer} 而不是自造 {@code Validator} Bean：
     * 后者会丢掉 Boot 默认装配的 MessageSource、约束校验器工厂与 method validation 支持。
     *
     * <p>为什么换 {@code MessageInterpolator} 而不是 {@code HibernateValidatorConfiguration#defaultLocale}：
     * 后者对注解消息插值不生效（实测 zh_CN 机器仍是中文），详见 {@link EnglishMessageInterpolator}。
     */
    @Bean
    @ConditionalOnClass(name = "jakarta.validation.MessageInterpolator")
    public ValidationConfigurationCustomizer hubValidationLocaleCustomizer() {
        return configuration -> configuration.messageInterpolator(
                new EnglishMessageInterpolator(configuration.getDefaultMessageInterpolator()));
    }

    /**
     * 只有真正接 MyBatis-Plus 的模块（history / ops）才需要字段填充。
     * 按类存在与否注册，避免在没用 MP 的模块里也生成一个无用 Bean。
     */
    @Bean
    @ConditionalOnClass(name = "com.baomidou.mybatisplus.core.handlers.MetaObjectHandler")
    @ConditionalOnMissingBean
    public HubMetaObjectHandler hubMetaObjectHandler() {
        return new HubMetaObjectHandler();
    }
}
