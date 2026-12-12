package com.komoxyz.hub.common.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.postgresql.util.PGobject;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;

/**
 * {@code jsonb} 列的类型处理器。
 *
 * <p>解决的是这个报错：
 * <pre>
 * column "properties" is of type jsonb but expression is of type character varying
 * </pre>
 *
 * <p><b>不要用 {@code stringtype=unspecified} 绕过。</b>那个开关会把所有 String 参数
 * 变成 unknown 类型交给 PG 猜，{@code LIKE} 会报
 * {@code operator does not exist: text ~~ unknown}，uuid 列也会时对时错。
 * 显式给 {@link PGobject} 才是可控的做法。
 *
 * <p>配套要求：实体类必须标 {@code @TableName(autoResultMap = true)}，
 * 否则 MP 不会用到这里注册的 handler，读出来恒为 null。
 */
public class JsonbTypeHandler extends BaseTypeHandler<Object> {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, Object parameter, JdbcType jdbcType)
            throws SQLException {
        PGobject jsonb = new PGobject();
        jsonb.setType("jsonb");
        try {
            jsonb.setValue(MAPPER.writeValueAsString(parameter));
        } catch (JsonProcessingException e) {
            // 抛 SQLException 而不是 IllegalArgumentException：让 MyBatis 的异常链能带上列信息
            throw new SQLException("无法序列化为 jsonb: " + parameter.getClass().getName(), e);
        }
        ps.setObject(i, jsonb);
    }

    @Override
    public Object getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return parse(rs.getString(columnName));
    }

    @Override
    public Object getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return parse(rs.getString(columnIndex));
    }

    @Override
    public Object getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return parse(cs.getString(columnIndex));
    }

    private Object parse(String json) throws SQLException {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            // 反序列化成 Map/List/标量，而不是 JsonNode：
            // 上层多数场景直接当 Map 用，保持与写入前的形态一致。
            return MAPPER.readValue(json, Object.class);
        } catch (JsonProcessingException e) {
            throw new SQLException("无法解析 jsonb 列", e);
        }
    }

    /** 供需要强类型时使用。 */
    @SuppressWarnings("unchecked")
    public static <T> T convert(Object raw, Class<T> target) {
        if (raw == null) {
            return null;
        }
        return MAPPER.convertValue(raw, target);
    }

    /** 便于构造只读视图，避免调用方直接改到缓存里的对象。 */
    public static Map<String, Object> asMap(Object raw) {
        return convert(raw, Map.class);
    }
}
