package com.smartkey.auth.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    private static final String[] API_DOCS_PATHS = {"/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml",
            "/swagger-ui/**", "/swagger-ui.html"};

    //api docs are public only where springdoc is switched on (development profile), denied everywhere else
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled)
            throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> {
                    if (apiDocsEnabled) {
                        authorize.requestMatchers(API_DOCS_PATHS).permitAll();
                    } else {
                        authorize.requestMatchers(API_DOCS_PATHS).denyAll();
                    }
                    authorize
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // Public booking submission is intentionally available without an account.
                        .requestMatchers(HttpMethod.POST, "/api/reservations").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/properties/*/reservations").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/**").permitAll()
                        .requestMatchers("/api/public/cleaning-tasks/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/staff-invitations/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/reservations/*/cancel").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/reservations/*/stay-time-requests").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/reservations/*/check-in").permitAll()
                        //the key box authenticates with its own header, checked in the controller
                        .requestMatchers("/api/device/**").permitAll()
                        .requestMatchers("/api/cabins", "/api/cabins/**", "/api/reservations", "/api/reservations/**",
                                "/api/key-boxes", "/api/key-boxes/**", "/api/message-templates/**",
                                "/api/messages/**", "/api/properties/**", "/api/calendar/**",
                                "/api/payments/**", "/api/reports/**", "/api/owner/**",
                                "/api/ical/**", "/api/expenses/**").hasRole("OWNER")
                        .requestMatchers("/api/cleaning/**", "/api/maintenance/**").hasRole("OWNER")
                        .requestMatchers("/api/staff/**").hasRole("STAFF")
                        .requestMatchers("/api/**").hasRole("OWNER")
                        .anyRequest().authenticated();
                })
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .build();
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        authoritiesConverter.setAuthoritiesClaimName("role");
        authoritiesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        return converter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
