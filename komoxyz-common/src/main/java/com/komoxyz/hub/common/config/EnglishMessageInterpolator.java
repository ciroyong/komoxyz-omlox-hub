package com.komoxyz.hub.common.config;

import jakarta.validation.MessageInterpolator;

import java.util.Locale;

/**
 * 把校验消息的语言钉死成英文。
 *
 * <p>为什么不能只靠 {@code HibernateValidatorConfiguration#defaultLocale(Locale)}：
 * 该开关只影响"未指定 locale"的构建路径，注解消息在插值时仍然读
 * {@code Locale.getDefault()}（实测 zh_CN 机器上依然是 {@code "不能为null"}）。
 *
 * <p>这里改用最外层的 {@link MessageInterpolator} 兜住两条入口：无论调用方
 * 传不传 locale，都只把 {@link Locale#ENGLISH} 交给底层插值器。模板、EL、
 * 参数拼接全部沿用官方实现，只换语言。
 *
 * <p>线程安全：无状态委托，可被 ValidatorFactory 全局共享。
 */
final class EnglishMessageInterpolator implements MessageInterpolator {

    private final MessageInterpolator delegate;

    EnglishMessageInterpolator(MessageInterpolator delegate) {
        this.delegate = delegate;
    }

    @Override
    public String interpolate(String template, Context context) {
        return delegate.interpolate(template, context, Locale.ENGLISH);
    }

    @Override
    public String interpolate(String template, Context context, Locale locale) {
        // 刻意忽略入参 locale：JVM 默认值、客户端 Accept-Language、@Valid 的 Locale 都不改变消息语言
        return delegate.interpolate(template, context, Locale.ENGLISH);
    }
}
