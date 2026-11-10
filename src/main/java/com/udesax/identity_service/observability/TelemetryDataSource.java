package com.udesax.identity_service.observability;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

final class TelemetryDataSource extends DelegatingDataSource implements AutoCloseable {
    private final Tracer tracer;

    TelemetryDataSource(DataSource source, Tracer tracer) {
        super(source);
        this.tracer = tracer;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return wrap(super.getConnection(), Connection.class);
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return wrap(super.getConnection(username, password), Connection.class);
    }

    @Override
    public void close() throws Exception {
        if (getTargetDataSource() instanceof AutoCloseable source) {
            source.close();
        }
    }

    private <T> T wrap(T target, Class<T> type) {
        return type.cast(Proxy.newProxyInstance(
                TelemetryDataSource.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
                    if (target instanceof Statement
                            && method.getName().startsWith("execute")
                            && Span.current().getSpanContext().isValid()) {
                        Span span = tracer.spanBuilder("PostgreSQL")
                                .setSpanKind(SpanKind.CLIENT)
                                .setAttribute("db.system.name", "postgresql")
                                .startSpan();
                        try (Scope scope = span.makeCurrent()) {
                            return invoke(target, method, args);
                        } catch (Throwable failure) {
                            span.setStatus(StatusCode.ERROR);
                            throw failure;
                        } finally {
                            span.end();
                        }
                    }
                    Object result = invoke(target, method, args);
                    if (result instanceof CallableStatement statement) {
                        return wrap(statement, CallableStatement.class);
                    }
                    if (result instanceof PreparedStatement statement) {
                        return wrap(statement, PreparedStatement.class);
                    }
                    if (result instanceof Statement statement) {
                        return wrap(statement, Statement.class);
                    }
                    return result;
                }));
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
