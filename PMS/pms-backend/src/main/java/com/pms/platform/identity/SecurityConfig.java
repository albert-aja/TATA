package com.pms.platform.identity;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtIssuerAuthenticationManagerResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableMethodSecurity
class SecurityConfig {

    @Bean
    AuthenticationManagerResolver<HttpServletRequest> issuerResolver(
            IdentityProperties properties, IssuerDecoderFactory decoders, IdentityJwtConverter converter) {
        Map<String, AuthenticationManager> byIssuer = new HashMap<>();
        for (IdentityProperties.Issuer issuer : properties.issuers()) {
            JwtAuthenticationProvider provider = new JwtAuthenticationProvider(decoders.create(issuer));
            provider.setJwtAuthenticationConverter(converter);
            byIssuer.put(issuer.issuer(), provider::authenticate);
        }
        return new JwtIssuerAuthenticationManagerResolver(byIssuer::get);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            AuthenticationManagerResolver<HttpServletRequest> resolver,
                                            ApiAuthenticationEntryPoint entryPoint) throws Exception {
        http.cors(c -> { })
            .csrf(c -> c.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .headers(h -> h
                .contentTypeOptions(Customizer.withDefaults())
                .frameOptions(f -> f.deny())
                .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
            .authorizeHttpRequests(a -> a
                .requestMatchers(
                        "/actuator/health",
                        "/actuator/health/liveness",
                        "/actuator/health/readiness",
                        "/integration/v1/**",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html").permitAll()
                .anyRequest().authenticated())
            .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint))
            .oauth2ResourceServer(o -> o
                .authenticationManagerResolver(resolver)
                .authenticationEntryPoint(entryPoint));
        return http.build();
    }

    /** Only the configured web origin(s) may call the API from a browser; never a wildcard. */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${pms.web.allowed-origin:http://localhost:5174}") String allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(allowedOrigins.split(",")).map(String::trim).filter(o -> !o.isEmpty()).toList());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Correlation-Id", "X-App-Version", "X-App-Platform"));
        config.setExposedHeaders(List.of("X-Total-Count", "X-Next-Cursor", "X-Correlation-Id", "Content-Disposition", "Idempotency-Replayed"));
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
