package ru.pixie.cabinet.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class CabinetSecurityConfig {

    @Bean
    public SecurityFilterChain cabinetFilterChain(
            HttpSecurity http,
            CabinetJwtService jwtService,
            CabinetSessionService sessionService,
            @Value("${pixie.auth.cookie-secure:false}") boolean cookieSecure
    ) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/login", "/login.html",
                                "/legacy/login", "/legacy/login.html",
                                "/legacy/style.css", "/legacy/cabinet.js",
                                "/auth/**",
                                "/api/cabinet/auth/**",
                                "/api/cabinet/internal/auth/**",
                                "/style.css", "/cabinet.js", "/assets/**", "/favicon.ico"
                        ).permitAll()
                        .requestMatchers("/api/cabinet/**").authenticated()
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex.authenticationEntryPoint((req, res, e) -> {
                    String rel = CabinetJwtFilter.relativePath(req);
                    String ctx = req.getContextPath() == null ? "" : req.getContextPath();
                    if (rel != null && rel.startsWith("/api/")) {
                        res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                        res.setContentType("application/json;charset=UTF-8");
                        res.getWriter().write("{\"error\":\"Требуется вход через Telegram\"}");
                    } else {
                        res.sendRedirect(ctx + "/login");
                    }
                }))
                .addFilterBefore(new CabinetJwtFilter(jwtService, sessionService, cookieSecure), UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
