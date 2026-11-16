package com.udesax.identity_service.observability;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class TelemetryDataSourceTest {
    @Test
    void everyStatementKindAndErrorIsSafeAndOriginalExceptionSurvives() throws Exception {
        InMemorySpanExporter spans = InMemorySpanExporter.create();
        try (var runtime = new TelemetryRuntime(
                TelemetrySettings.from(TelemetrySettingsTest.valid()),
                spans,
                InMemoryMetricExporter.create(),
                InMemoryLogRecordExporter.create(),
                value -> {})) {
            DataSource source = mock(DataSource.class, withSettings().extraInterfaces(AutoCloseable.class));
            Connection connection = mock(Connection.class);
            Statement statement = mock(Statement.class);
            PreparedStatement prepared = mock(PreparedStatement.class);
            CallableStatement callable = mock(CallableStatement.class);
            SQLException failure = new SQLException("private@example.invalid token");
            when(source.getConnection("fake-user", "fake-password")).thenReturn(connection);
            when(connection.createStatement()).thenReturn(statement);
            when(connection.prepareStatement(anyString())).thenReturn(prepared);
            when(connection.prepareCall(anyString())).thenReturn(callable);
            when(callable.execute()).thenThrow(failure);
            TelemetryDataSource wrapper = new TelemetryDataSource(source, runtime.sdk.getTracer("test"));
            var wrapped = wrapper.getConnection("fake-user", "fake-password");
            wrapped.setAutoCommit(false);
            wrapped.createStatement().execute("secret SQL outside request");
            var parent = runtime.sdk.getTracer("test").spanBuilder("request").startSpan();
            try (Scope scope = parent.makeCurrent()) {
                wrapped.createStatement().executeUpdate("delete from users where email='private@example.invalid'");
                wrapped.prepareStatement("secret SQL").executeBatch();
                assertThatThrownBy(() -> wrapped.prepareCall("secret SQL").execute())
                        .isSameAs(failure);
            } finally {
                parent.end();
            }
            wrapper.close();
            verify((AutoCloseable) source).close();
            runtime.flush();
            assertThat(spans.getFinishedSpanItems()).hasSize(4);
            assertThat(spans.getFinishedSpanItems().toString())
                    .doesNotContain("private@example.invalid", "secret SQL", "token");
            assertThat(spans.getFinishedSpanItems().stream()
                            .filter(s -> s.getStatus().getStatusCode().name().equals("ERROR"))
                            .toList())
                    .singleElement()
                    .satisfies(s -> {
                        assertThat(s.getStatus().getDescription()).isEmpty();
                        assertThat(s.getEvents()).isEmpty();
                        assertThat(s.getAttributes().size()).isEqualTo(1);
                    });
            new TelemetryDataSource(mock(DataSource.class), runtime.sdk.getTracer("test")).close();
        }
    }
}
