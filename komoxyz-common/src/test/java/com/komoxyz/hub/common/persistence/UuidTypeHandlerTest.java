package com.komoxyz.hub.common.persistence;

import org.junit.jupiter.api.Test;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code uuid} 列的 handler：MyBatis 3.5.x 不带 UUIDTypeHandler，
 * 少了它 {@code resultMap} 在启动时就会抛 "No typehandler found for property id"。
 */
class UuidTypeHandlerTest {

    private final UuidTypeHandler handler = new UuidTypeHandler();

    @Test
    void writesUuidAsObjectSoPgCanUseItsNativeUuidType() throws SQLException {
        PreparedStatement ps = mock(PreparedStatement.class);
        UUID id = UUID.randomUUID();

        handler.setNonNullParameter(ps, 2, id, null);

        verify(ps).setObject(eq(2), eq(id));
    }

    @Test
    void readsUuidFromColumnNameAndIndex() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        UUID id = UUID.randomUUID();
        when(rs.getString("id")).thenReturn(id.toString());
        when(rs.getString(3)).thenReturn(id.toString());

        assertThat(handler.getNullableResult(rs, "id")).isEqualTo(id);
        assertThat(handler.getNullableResult(rs, 3)).isEqualTo(id);
    }

    @Test
    void blankColumnBecomesNull() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("trackable_id")).thenReturn("  ");

        assertThat(handler.getNullableResult(rs, "trackable_id")).isNull();
    }

    @Test
    void malformedUuidSurfacesAsSqlException() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("id")).thenReturn("not-a-uuid");

        assertThatThrownBy(() -> handler.getNullableResult(rs, "id"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("uuid");
    }
}
