package com.udesax.identity_service.config;

import com.udesax.identity_service.service.AccessTokenValidationService;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of("http://localhost:8082"));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http, AccessTokenValidationService accessTokenValidationService, Environment environment)
            throws Exception {
        String internalApiKey = environment.getProperty("internal.api-key", "");
        return http.cors(cors -> {})
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers("/auth/**", "/actuator/**", "/media/**")
                        .permitAll()
                        .requestMatchers("/internal/**")
                        .hasRole("SERVICE")
                        // Rol actual de Identity (el filtro JWT lo lee de la base, no del token).
                        // La exportacion (#169) es exclusiva de SUPERADMIN: va antes del comodin.
                        .requestMatchers("/admin/users/export")
                        .hasRole("SUPERADMIN")
                        // La gestion de administradores (#50) es exclusiva de SUPERADMIN: va antes del comodin.
                        .requestMatchers("/admin/admins", "/admin/admins/**")
                        .hasRole("SUPERADMIN")
                        // Solo SUPERADMIN puede consultar el historial de acciones administrativas.
                        .requestMatchers("/admin/audit-logs", "/admin/audit-logs/**")
                        .hasRole("SUPERADMIN")
                        .requestMatchers("/admin/**")
                        .hasAnyRole("MODERATOR", "SUPERADMIN")
                        .anyRequest()
                        .authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(
                                (request, response, exception) -> response.sendError(HttpStatus.UNAUTHORIZED.value()))
                        // El 403 se escribe directo: con sendError el contenedor reenvía a /error,
                        // donde el filtro JWT no corre, y el request termina como anónimo en 401.
                        .accessDeniedHandler((request, response, exception) -> {
                            response.setStatus(HttpStatus.FORBIDDEN.value());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write("{\"error\":\"Acceso denegado\"}");
                        }))
                .addFilterBefore(
                        new JwtAuthenticationFilter(accessTokenValidationService),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(
                        new InternalApiKeyAuthenticationFilter(internalApiKey),
                        UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
