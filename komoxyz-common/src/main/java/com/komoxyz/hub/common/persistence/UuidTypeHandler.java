package com.komoxyz.hub.common.persistence;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * {@code uuid} 列的类型处理器。
 *
 * <p><b>为什么必须自己写</b>：MyBatis 3.5.7 / 3.5.16 的 {@code TypeHandlerRegistry}
 * 都没有注册 {@code UUID}（实测 jar 内不存在 {@code UUIDTypeHandler}）。
 * {@code resultMap} 解析到 {@code <id property="id" column="id"/>} 时会直接抛
 * {@code IllegalStateException: No typehandler found for property id} —— 应用启动失败，
 * 而不是运行期才出问题。
 *
 * <p>不要用 {@code javaType="java.lang.String"} 绕过：那只是把读取侧救回来，
 * 写入侧 {@code #{it.id}} 仍然拿不到 handler。
 *
 * <p>写入用 {@code setObject} 而不是 {@code setString}：PG 驱动对 {@code UUID}
 * 会走 {@code setUuid}（目标列为 {@code uuid} 时），避免依赖 unknown 字面量的隐式转换。
 */
public class UuidTypeHandler extends BaseTypeHandler<UUID> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, UUID parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setObject(i, parameter);
    }

    @Override
    public UUID getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return parse(rs.getString(columnName));
    }

    @Override
    public UUID getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return parse(rs.getString(columnIndex));
    }

    @Override
    public UUID getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return parse(cs.getString(columnIndex));
    }

    private static UUID parse(String value) throws SQLException {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            // 抛 SQLException：让异常链带上列上下文，而不是一个裸的 IllegalArgumentException
            throw new SQLException("无法解析 uuid 列: " + value, e);
        }
    }
}
