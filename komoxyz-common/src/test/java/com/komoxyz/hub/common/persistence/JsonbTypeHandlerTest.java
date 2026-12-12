package com.komoxyz.hub.common.persistence;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.postgresql.util.PGobject;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T07 §7「jsonb handler：properties 写入时是 PGobject（不是 String）」。
 *
 * <p>这条断言防的是真实踩过的报错：
 * {@code column "properties" is of type jsonb but expression is of type character varying}。
 * 只看 XML 里写了 {@code typeHandler=...} 不够 —— handler 内部把值包成什么类型才是关键，
 * 所以这里 mock {@code PreparedStatement}，直接检查 {@code setObject} 的入参。
 */
class JsonbTypeHandlerTest {

    private final JsonbTypeHandler handler = new JsonbTypeHandler();

    @Test
    void writesPgObjectWithJsonbType() throws SQLException {
        PreparedStatement ps = mock(PreparedStatement.class);

        handler.setNonNullParameter(ps, 3, Map.of("battery", 87), null);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(ps).setObject(eq(3), captor.capture());

        assertThat(captor.getValue()).isInstanceOf(PGobject.class);
        PGobject jsonb = (PGobject) captor.getValue();
        assertThat(jsonb.getType()).isEqualTo("jsonb");
        assertThat(jsonb.getValue()).contains("\"battery\"").contains("87");
    }

    @Test
    void readsJsonBackAsMap() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("properties")).thenReturn("{\"battery\":87}");
        when(rs.getString(4)).thenReturn("[1,2]");

        assertThat(handler.getNullableResult(rs, "properties")).isEqualTo(Map.of("battery", 87));
        assertThat(handler.getNullableResult(rs, 4)).isEqualTo(java.util.List.of(1, 2));
    }

    @Test
    void blankColumnBecomesNull() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("properties")).thenReturn("   ");

        assertThat(handler.getNullableResult(rs, "properties")).isNull();
    }

    @Test
    void malformedJsonSurfacesAsSqlException() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("properties")).thenReturn("{not json");

        assertThatThrownBy(() -> handler.getNullableResult(rs, "properties"))
                .isInstanceOf(SQLException.class);
    }

    @Test
    void unserializableValueSurfacesAsSqlException() throws SQLException {
        PreparedStatement ps = mock(PreparedStatement.class);

        // 自引用对象会让 Jackson 抛 JsonMappingException，必须转成 SQLException 带上列上下文
        assertThatThrownBy(() -> handler.setNonNullParameter(ps, 1, new SelfReference(), null))
                .isInstanceOf(SQLException.class);
        verify(ps, org.mockito.Mockito.never()).setObject(eq(1), any());
    }

    /** 序列化时必然循环引用的对象。 */
    static final class SelfReference {
        @SuppressWarnings("unused")
        public SelfReference getSelf() {
            return this;
        }
    }
}
