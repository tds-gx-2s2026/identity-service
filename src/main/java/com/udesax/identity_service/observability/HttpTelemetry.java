package com.udesax.identity_service.observability;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.handler.PropagatingReceiverTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingSenderTracingObservationHandler;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelSpan;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

final class HttpTelemetry {
    private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");
    private static final String START = HttpTelemetry.class.getName() + ".start";
    private final TelemetryRuntime runtime;
    private final OtelTracer tracer;
    private final OtelPropagator propagator;

    HttpTelemetry(TelemetryRuntime runtime) {
        this.runtime = runtime;
        var otelTracer = runtime.sdk.getTracer("udesa-x.identity.http");
        tracer = new OtelTracer(otelTracer, new OtelCurrentTraceContext(), event -> {});
        propagator = new OtelPropagator(runtime.sdk.getPropagators(), otelTracer);
    }

    void configure(ObservationRegistry registry) {
        registry.observationConfig()
                .observationPredicate((name, context) ->
                        !(context instanceof ServerRequestObservationContext server) || !probe(server.getCarrier()))
                .observationHandler(new ServerHandler())
                .observationHandler(new ClientHandler());
    }

    static String method(String method) {
        return METHODS.contains(method) ? method : "_OTHER";
    }

    private static boolean probe(HttpServletRequest request) {
        return "/actuator/health"
                .equals(request.getRequestURI()
                        .substring(request.getContextPath().length()));
    }

    OncePerRequestFilter requestIds() {
        return new OncePerRequestFilter() {
            @Override
            protected boolean shouldNotFilter(HttpServletRequest request) {
                return probe(request);
            }

            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                String received = request.getHeader("X-Request-Id");
                String id = received != null
                                && received.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                        ? UUID.fromString(received).toString()
                        : UUID.randomUUID().toString();
                response.setHeader("X-Request-Id", id);
                try (Scope scope =
                        Context.current().with(TelemetryRuntime.REQUEST_ID, id).makeCurrent()) {
                    chain.doFilter(request, response);
                }
            }
        };
    }

    private final class ServerHandler
            extends PropagatingReceiverTracingObservationHandler<ServerRequestObservationContext> {
        ServerHandler() {
            super(tracer, propagator);
        }

        @Override
        public boolean supportsContext(Observation.Context context) {
            return context instanceof ServerRequestObservationContext;
        }

        @Override
        public void onStart(ServerRequestObservationContext context) {
            super.onStart(context);
            context.put(START, System.nanoTime());
        }

        @Override
        public void onError(ServerRequestObservationContext context) {
            // El status se registra al finalizar; no capturar mensaje ni stack.
        }

        @Override
        public void onStop(ServerRequestObservationContext context) {
            Span span = OtelSpan.toOtel(getRequiredSpan(context));
            int status = context.getResponse().getStatus();
            if (context.getError() != null && status < 400) {
                status = 500;
            }
            boolean missingResource = status == 404
                    && context.getCarrier().getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE)
                            instanceof ResourceHttpRequestHandler;
            String route = context.getPathPattern() == null || missingResource ? "unmatched" : context.getPathPattern();
            String method = method(context.getCarrier().getMethod());
            Attributes attributes = Attributes.builder()
                    .put("http.request.method", method)
                    .put("http.route", route)
                    .put("http.response.status_code", status)
                    .build();
            span.updateName(method + " " + route);
            span.setAllAttributes(attributes);
            if (status >= 500) {
                span.setStatus(StatusCode.ERROR);
            }
            long started = context.get(START);
            double elapsed = (System.nanoTime() - started) / 1_000_000_000.0;
            Context parent = Context.root().with(span);
            runtime.requests.add(1, attributes, parent);
            runtime.duration.record(elapsed, attributes, parent);
            String level = status >= 500 ? "error" : status >= 400 ? "warn" : "info";
            var fields = TelemetryRuntime.fields(System.currentTimeMillis(), level, "HTTP request completed", span);
            fields.put("route", route);
            fields.put("method", method);
            fields.put("status", status);
            fields.put("duration_ms", Math.round(elapsed * 1000));
            fields.put("request_id", context.getResponse().getHeader("X-Request-Id"));
            fields.put("trace_sampled", span.getSpanContext().isSampled());
            runtime.emit(fields, span);
            span.end();
        }
    }

    private final class ClientHandler
            extends PropagatingSenderTracingObservationHandler<ClientRequestObservationContext> {
        ClientHandler() {
            super(tracer, propagator);
        }

        @Override
        public boolean supportsContext(Observation.Context context) {
            return context instanceof ClientRequestObservationContext;
        }

        @Override
        public io.micrometer.tracing.Span createSenderSpan(ClientRequestObservationContext context) {
            var builder = tracer.spanBuilder().kind(io.micrometer.tracing.Span.Kind.CLIENT);
            var parent = getParentSpan(context);
            if (parent != null) {
                builder.setParent(parent.context());
            }
            return builder.start();
        }

        @Override
        public void onStart(ClientRequestObservationContext context) {
            super.onStart(context);
            String id = Context.current().get(TelemetryRuntime.REQUEST_ID);
            if (id != null) {
                context.getCarrier().getHeaders().set("X-Request-Id", id);
            }
        }

        @Override
        public void onError(ClientRequestObservationContext context) {
            // No capturar excepciones de red: pueden incluir URL o credenciales.
        }

        @Override
        public void onStop(ClientRequestObservationContext context) {
            Span span = OtelSpan.toOtel(getRequiredSpan(context));
            String method = method(context.getCarrier().getMethod().name());
            span.updateName("HTTP " + method);
            span.setAttribute("http.request.method", method);
            if (context.getResponse() != null) {
                try {
                    int status = context.getResponse().getStatusCode().value();
                    span.setAttribute("http.response.status_code", status);
                    if (status >= 500) {
                        span.setStatus(StatusCode.ERROR);
                    }
                } catch (IOException unavailable) {
                    span.setStatus(StatusCode.ERROR);
                }
            }
            if (context.getError() != null) {
                span.setStatus(StatusCode.ERROR);
            }
            span.end();
        }
    }
}
