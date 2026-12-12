package org.springframework.dao;

/**
 * 仅用于测试的探针类。
 *
 * <p>common 的 pom 刻意不引 {@code spring-tx}，但 {@code HubExceptionHandler} 需要把
 * {@code DuplicateKeyException} 映射成 409。实现按<b>类名前缀</b>判断，所以这里用一个
 * 包名 + 前缀都匹配的假异常来验证该分支 —— 真实运行时命中的是 spring-tx 里的
 * {@code org.springframework.dao.DuplicateKeyException}。
 */
public class DuplicateKeyProbeException extends RuntimeException {

    public DuplicateKeyProbeException() {
        super("duplicate key value violates unique constraint");
    }
}
