package ru.pixie.cabinet.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class CabinetJwtFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(CabinetJwtFilter.class);
    private static final Set<String> TRUSTED_PROXIES = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");

    private final CabinetJwtService jwtService;
    private final CabinetSessionService sessionService;
    private final boolean cookieSecure;

    public CabinetJwtFilter(
            CabinetJwtService jwtService,
            CabinetSessionService sessionService,
            boolean cookieSecure
    ) {
        this.jwtService = jwtService;
        this.sessionService = sessionService;
        this.cookieSecure = cookieSecure;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = relativePath(request);
        if (uri == null) return false;
        return uri.equals("/login")
                || uri.equals("/login.html")
                || uri.equals("/style.css")
                || uri.equals("/cabinet.js")
                || uri.equals("/favicon.ico")
                || uri.startsWith("/assets/")
                || uri.startsWith("/legacy/style.css")
                || uri.startsWith("/legacy/cabinet.js")
                || uri.equals("/api/cabinet/auth/config")
                || uri.startsWith("/api/cabinet/internal/auth/");
    }

    private static boolean isAnonymousAuthEndpoint(String relPath) {
        if (relPath == null) return false;
        return relPath.equals("/api/cabinet/auth/logout")
                || relPath.equals("/api/cabinet/auth/code/verify")
                || relPath.equals("/api/cabinet/auth/qr/create")
                || relPath.equals("/api/cabinet/auth/qr/poll")
                || relPath.equals("/api/cabinet/auth/telegram-ref/request")
                || relPath.equals("/api/cabinet/auth/dev-login")
                || relPath.equals("/api/cabinet/auth/telegram-widget")
                || relPath.equals("/api/cabinet/auth/telegram-code/request")
                || relPath.equals("/api/cabinet/auth/telegram-code/verify")
                || relPath.equals("/auth/magic");
    }

    public static String relativePath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) return null;
        String ctx = request.getContextPath();
        if (ctx != null && !ctx.isEmpty() && uri.startsWith(ctx)) {
            String rel = uri.substring(ctx.length());
            return rel.isEmpty() ? "/" : rel;
        }
        return uri;
    }

    public static String resolveCookiePath(HttpServletRequest request) {
        String ctx = request != null ? request.getContextPath() : null;
        return (ctx == null || ctx.isBlank()) ? "/" : ctx;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        // Defense-in-depth CSRF check for ALL browser mutations (including /auth/magic, logout, qr, code verify)
        if (isMutatingMethod(request.getMethod()) && isCrossOriginBrowserRequest(request)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"Недопустимый источник запроса (Origin mismatch)\"}");
            return;
        }

        // Skip DB refresh lookup on unauthenticated login/logout endpoints AFTER Origin CSRF check passes
        if (isAnonymousAuthEndpoint(relativePath(request))) {
            filterChain.doFilter(request, response);
            return;
        }

        String accessToken = extractAccessToken(request);
        Optional<CabinetPrincipal> principalOpt = accessToken != null
                ? jwtService.verifyToken(accessToken)
                : Optional.empty();

        // Transparently renew short-lived access JWT using the 60-day server-side refresh cookie
        if (principalOpt.isEmpty() && sessionService != null) {
            String refreshToken = extractCookie(request, CabinetJwtService.REFRESH_COOKIE_NAME);
            if (refreshToken != null) {
                try {
                    Optional<CabinetSessionService.IssuedSession> renewed = sessionService.refreshSession(
                            refreshToken,
                            request.getHeader("User-Agent"),
                            resolveClientIp(request)
                    );
                    if (renewed.isPresent()) {
                        CabinetSessionService.IssuedSession s = renewed.get();
                        String cPath = resolveCookiePath(request);
                        principalOpt = Optional.of(s.principal());
                        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(CabinetJwtService.ACCESS_COOKIE_NAME, s.accessToken())
                                .httpOnly(true)
                                .secure(cookieSecure)
                                .path(cPath)
                                .maxAge(Duration.ofSeconds(s.accessTtlSeconds()))
                                .sameSite("Lax")
                                .build().toString());
                        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(CabinetJwtService.REFRESH_COOKIE_NAME, s.refreshToken())
                                .httpOnly(true)
                                .secure(cookieSecure)
                                .path(cPath)
                                .maxAge(Duration.ofSeconds(s.refreshTtlSeconds()))
                                .sameSite("Lax")
                                .build().toString());
                    } else {
                        String cPath = resolveCookiePath(request);
                        // Clear invalid/revoked cookies so we don't hit DB on every subsequent request
                        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(CabinetJwtService.REFRESH_COOKIE_NAME, "")
                                .httpOnly(true).secure(cookieSecure).path(cPath).maxAge(0).sameSite("Lax").build().toString());
                        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(CabinetJwtService.ACCESS_COOKIE_NAME, "")
                                .httpOnly(true).secure(cookieSecure).path(cPath).maxAge(0).sameSite("Lax").build().toString());
                        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(CabinetJwtService.COOKIE_NAME, "")
                                .httpOnly(true).secure(cookieSecure).path(cPath).maxAge(0).sameSite("Lax").build().toString());
                    }
                } catch (Exception ex) {
                    log.warn("Refresh session check failed gracefully: {}", ex.getMessage());
                }
            }
        }

        principalOpt.ifPresent(principal -> {
            var auth = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_CLIENT"))
            );
            SecurityContextHolder.getContext().setAuthentication(auth);
        });

        filterChain.doFilter(request, response);
    }

    private static String extractAccessToken(HttpServletRequest req) {
        String authHeader = req.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7).trim();
        }
        String access = extractCookie(req, CabinetJwtService.ACCESS_COOKIE_NAME);
        if (access != null) return access;
        return extractCookie(req, CabinetJwtService.COOKIE_NAME);
    }

    public static String extractCookie(HttpServletRequest req, String name) {
        Cookie[] cookies = req.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (name.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
                return c.getValue();
            }
        }
        return null;
    }

    /**
     * Resolves client IP safely: only trusts {@code X-Forwarded-For} / {@code X-Real-IP} when the direct
     * peer address is a trusted local reverse proxy (prevents rate-limit bypass via header spoofing).
     */
    public static String resolveClientIp(HttpServletRequest req) {
        String remote = req.getRemoteAddr() != null ? req.getRemoteAddr().trim() : "unknown";
        if (TRUSTED_PROXIES.contains(remote)) {
            String realIp = req.getHeader("X-Real-IP");
            if (realIp != null && !realIp.isBlank()) {
                return realIp.trim();
            }
            String xff = req.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) {
                String[] hops = xff.split(",");
                // Rightmost hop added by our trusted proxy is the real client IP
                for (int i = hops.length - 1; i >= 0; i--) {
                    String h = hops[i].trim();
                    if (!h.isEmpty() && !TRUSTED_PROXIES.contains(h)) {
                        return h;
                    }
                }
            }
        }
        return remote;
    }

    private static boolean isMutatingMethod(String method) {
        if (method == null) return false;
        return switch (method.toUpperCase()) {
            case "POST", "PUT", "PATCH", "DELETE" -> true;
            default -> false;
        };
    }

    private static boolean isCrossOriginBrowserRequest(HttpServletRequest req) {
        String authHeader = req.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return false;
        }
        String origin = req.getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            return false;
        }
        if ("null".equalsIgnoreCase(origin.trim())) {
            return true;
        }
        try {
            java.net.URI originUri = java.net.URI.create(origin.trim());
            String originScheme = originUri.getScheme();
            String originHost = originUri.getHost();
            if (originScheme == null || originHost == null || originHost.isBlank()) {
                return true;
            }
            int originPort = effectivePort(originScheme, originUri.getPort());

            // Tomcat RemoteIpValve (forward-headers-strategy=native) normalizes scheme/serverName/serverPort from trusted proxies
            String expectedScheme = req.getScheme();
            String expectedHost = req.getServerName();
            int expectedPort = effectivePort(expectedScheme, req.getServerPort());

            if (expectedHost == null || expectedHost.isBlank()) {
                return false;
            }
            if (!originHost.equalsIgnoreCase(expectedHost)) {
                return true;
            }
            if (expectedScheme != null && !expectedScheme.isBlank() && !originScheme.equalsIgnoreCase(expectedScheme)) {
                return true;
            }
            return originPort != expectedPort;
        } catch (Exception ex) {
            return true;
        }
    }

    private static int effectivePort(String scheme, int port) {
        if (port > 0) return port;
        if ("https".equalsIgnoreCase(scheme)) return 443;
        if ("http".equalsIgnoreCase(scheme)) return 80;
        return -1;
    }
}
