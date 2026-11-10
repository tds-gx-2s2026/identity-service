package com.udesax.identity_service.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import io.opentelemetry.api.trace.Span;
import java.util.LinkedHashMap;
import java.util.Locale;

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
                event.getTimeStamp(),
                event.getLevel().toString().toLowerCase(Locale.ROOT),
                event.getLoggerName().startsWith("com.udesax.") && event.getMessage() != null
                        ? event.getMessage()
                        : "Framework log",
                span);
        var stdoutFields = new LinkedHashMap<>(fields);
        stdoutFields.put("msg", event.getFormattedMessage());
        if (event.getThrowableProxy() != null) {
            stdoutFields.put("error", ThrowableProxyUtil.asString(event.getThrowableProxy()));
        }
        TelemetryRuntime runtime = telemetry;
        if (runtime == null) {
            System.out.println(TelemetryRuntime.json(stdoutFields));
        } else {
            runtime.emit(stdoutFields, fields, span);
        }
    }
}
