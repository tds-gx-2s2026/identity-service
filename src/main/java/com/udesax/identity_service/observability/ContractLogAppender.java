package com.udesax.identity_service.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import io.opentelemetry.api.trace.Span;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;

public class ContractLogAppender extends UnsynchronizedAppenderBase<ILoggingEvent> {
    private static volatile TelemetryRuntime telemetry;

    static void attach(TelemetryRuntime runtime) {
        telemetry = runtime;
    }

    static void detach(TelemetryRuntime runtime) {
        if (telemetry == runtime) {
            telemetry = null;
        }
    }

    @Override
    protected void append(ILoggingEvent event) {
        // El SDK puede avisar de una caída del exporter: no reexportar su diagnóstico.
        if (event.getLoggerName().startsWith("io.opentelemetry")
                || event.getLoggerName().startsWith("okhttp3")) {
            return;
        }
        Span span = Span.current();
        var fields = TelemetryRuntime.fields(
                event.getTimeStamp(), event.getLevel().toString().toLowerCase(Locale.ROOT), message(event), span);
        fields.put("logger", event.getLoggerName());
        addErrorFields(fields, event.getThrowableProxy());
        TelemetryRuntime runtime = telemetry;
        if (runtime == null) {
            System.out.println(TelemetryRuntime.json(fields));
        } else {
            runtime.emit(fields, span);
        }
    }

    private static String message(ILoggingEvent event) {
        if (event.getMessage() == null || !event.getLoggerName().startsWith("com.udesax.")) {
            return "Framework log";
        }
        // Spring Boot usa el logger de la aplicación para su diagnóstico de arranque.
        var callers = event.getCallerData();
        return callers.length > 0 && callers[0].getClassName().startsWith("com.udesax.")
                ? event.getMessage()
                : "Framework log";
    }

    private static void addErrorFields(Map<String, Object> fields, IThrowableProxy exception) {
        if (exception == null) {
            return;
        }
        var types = new ArrayList<String>();
        for (var cause = exception; cause != null && types.size() < 5; cause = cause.getCause()) {
            types.add(cause.getClassName());
        }
        fields.put("error_type", String.join(" > ", types));
        // El proxy sólo conserva clases y mensajes; SQLState vive en el Throwable real.
        if (exception instanceof ThrowableProxy proxy) {
            var visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
            for (Throwable cause = proxy.getThrowable();
                    cause != null && visited.add(cause);
                    cause = cause.getCause()) {
                if (cause instanceof SQLException sql) {
                    String code = sql.getSQLState();
                    if (code != null && code.matches("[A-Z0-9]{5}")) {
                        fields.put("error_code", code);
                        break;
                    }
                }
            }
        }
    }
}
