package ru.pixie.cabinet.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import ru.pixie.cabinet.security.CabinetJwtFilter;
import ru.pixie.cabinet.security.CabinetJwtService;
import ru.pixie.cabinet.security.CabinetPrincipal;
import ru.pixie.cabinet.security.CabinetSessionService;
import ru.pixie.cabinet.service.WorkspaceProvisionService;

import java.io.IOException;
import java.time.Duration;
import java.util.*;

@RestController
public class CabinetAuthController {

    private static final Logger log = LoggerFactory.getLogger(CabinetAuthController.class);

    public record DevLoginRequest(Long companyId) {}
    public record StandaloneCodeVerifyRequest(String code) {}
    public record CodeRequest(String userRef, Long companyId) {}
    public record CodeVerifyRequest(String userRef, String code) {}

    private final WorkspaceProvisionService provisionService;
    private final CabinetJwtService jwtService;
    private final CabinetSessionService sessionService;
    private final boolean cookieSecure;
    private final boolean devLoginEnabled;
    private final String botToken;
    private final String botUsername;

    public CabinetAuthController(
            WorkspaceProvisionService provisionService,
            CabinetJwtService jwtService,
            CabinetSessionService sessionService,
            @Value("${pixie.auth.cookie-secure:false}") boolean cookieSecure,
            @Value("${pixie.auth.dev-login-enabled:true}") boolean devLoginEnabled,
            @Value("${pixie.telegram.bot-token:}") String botToken,
            @Value("${pixie.telegram.bot-username:pixie_assistant_bot}") String botUsername
    ) {
        this.provisionService = provisionService;
        this.jwtService = jwtService;
        this.sessionService = sessionService;
        this.cookieSecure = cookieSecure;
        this.devLoginEnabled = devLoginEnabled;
        this.botToken = botToken;
        this.botUsername = botUsername;
    }

    @GetMapping("/api/cabinet/auth/config")
    public Map<String, Object> authConfig() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("botUsername", botUsername);
        out.put("telegramWidgetEnabled", false);
        out.put("botCodeLoginEnabled", true);
        out.put("devLoginEnabled", devLoginEnabled);
        out.put("showcaseSalons", devLoginEnabled ? provisionService.listShowcaseSalons() : List.of());
        return out;
    }

    /**
     * Seamless 1-click entry from Telegram bot or Pixie Mini App via one-time Magic Link token.
     * GET returns a minimal auto-submitting POST page so messenger/antivirus link-preview crawlers
     * cannot consume the one-time token before the user's browser opens it.
     */
    @GetMapping("/auth/magic")
    public void renderMagicLinkAutoPost(
            @RequestParam(value = "token", required = false) String token,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        String ctx = request.getContextPath() == null ? "" : request.getContextPath();
        if (token == null || token.isBlank() || token.length() > 256 || !token.matches("^[A-Za-z0-9_\\-]+$")) {
            response.sendRedirect(ctx + "/login?error=expired");
            return;
        }
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("text/html;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");
        response.setHeader("Pragma", "no-cache");
        response.setHeader("Referrer-Policy", "no-referrer");
        String html = """
                <!DOCTYPE html>
                <html lang="ru"><head><meta charset="utf-8"><meta name="referrer" content="no-referrer">
                <title>Вход в Пикси...</title></head>
                <body style="font-family:system-ui,-apple-system,sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;background:#0f172a;color:#e2e8f0">
                <form id="mf" method="POST" action="%s/auth/magic">
                  <input type="hidden" name="token" value="%s">
                  <noscript><button type="submit" style="padding:12px 24px;font-size:16px;border-radius:10px;border:none;background:#6366f1;color:#fff;cursor:pointer">Войти в личный кабинет Пикси</button></noscript>
                </form>
                <script>document.getElementById('mf').submit();</script>
                </body></html>
                """.formatted(ctx, token);
        response.getWriter().write(html);
    }

    /**
     * Atomically consumes the one-time Magic Link token via POST and establishes a 60-day sliding session.
     */
    @PostMapping("/auth/magic")
    public void consumeMagicLink(
            @RequestParam(value = "token", required = false) String token,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        String ctx = request.getContextPath() == null ? "" : request.getContextPath();
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        Optional<CabinetPrincipal> opt = (token != null && !token.isBlank())
                ? sessionService.consumeMagicLinkAtomic(token)
                : Optional.empty();
        if (opt.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_SEE_OTHER);
            response.setHeader("Location", ctx + "/login?error=expired");
            return;
        }
        issueSessionCookies(request, response, opt.get());
        response.setStatus(HttpServletResponse.SC_SEE_OTHER);
        response.setHeader("Location", ctx + "/");
    }

    /**
     * Variant 2A: Standalone 6-digit login code from Telegram bot (no username or phone needed).
     * Rate-limited per IP, atomically single-use, establishes a 60-day sliding session.
     */
    @PostMapping("/api/cabinet/auth/code/verify")
    public ResponseEntity<?> verifyStandaloneBotCode(
            @RequestBody(required = false) StandaloneCodeVerifyRequest req,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        if (req == null || req.code() == null || req.code().replaceAll("[^0-9]", "").length() != 6) {
            return ResponseEntity.badRequest().body(Map.of("error", "Введите 6-значный код из Telegram-бота Пикси"));
        }
        try {
            Optional<CabinetPrincipal> opt = sessionService.consumeBotLoginCode(
                    req.code(), CabinetJwtFilter.resolveClientIp(request));
            if (opt.isEmpty()) {
                return ResponseEntity.status(401).body(Map.of(
                        "error", "Код неверный или уже истёк. Нажмите «Войти с компьютера» в Telegram-боте, чтобы получить новый."
                ));
            }
            issueSessionCookies(request, response, opt.get());
            return ResponseEntity.ok(Map.of("ok", true, "principal", opt.get()));
        } catch (CabinetSessionService.RateLimitExceededException ex) {
            return ResponseEntity.status(429).body(Map.of("error", ex.getMessage()));
        }
    }

    /**
     * Official Telegram Login Widget verification (kept for backward compatibility if ever enabled).
     */
    @PostMapping("/api/cabinet/auth/telegram-widget")
    public ResponseEntity<?> telegramWidgetLogin(
            @RequestBody Map<String, String> payload,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        if (!jwtService.verifyTelegramLoginWidget(payload, botToken)) {
            return ResponseEntity.status(401).body(Map.of("error", "Подпись Telegram не прошла проверку"));
        }
        long tgId = Long.parseLong(payload.get("id"));
        Optional<CabinetPrincipal> existing = sessionService.findExistingPrincipal(tgId, null, null);
        if (existing.isEmpty()) {
            return ResponseEntity.status(403).body(Map.of("error", "Подписка для этого Telegram-аккаунта не найдена"));
        }
        issueSessionCookies(request, response, existing.get());
        return ResponseEntity.ok(Map.of("ok", true, "principal", existing.get()));
    }

    /**
     * Legacy dev-only 6-digit code request (kept only for dev-mode compatibility).
     */
    @PostMapping("/api/cabinet/auth/telegram-code/request")
    public ResponseEntity<?> requestCode(@RequestBody CodeRequest req) {
        if (!devLoginEnabled) {
            return ResponseEntity.status(403).body(Map.of("error", "Получите 6-значный код прямо в Telegram-боте Пикси"));
        }
        if (req == null || req.userRef() == null || req.userRef().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Укажите Telegram @username или номер телефона"));
        }
        try {
            return ResponseEntity.ok(provisionService.requestTelegramLoginCode(req.userRef(), req.companyId()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Legacy 6-digit code verify (delegates to Variant 2A if userRef is empty).
     */
    @PostMapping("/api/cabinet/auth/telegram-code/verify")
    public ResponseEntity<?> verifyCode(
            @RequestBody CodeVerifyRequest req,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        if (req == null || req.code() == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Введите 6-значный код"));
        }
        if (req.userRef() == null || req.userRef().isBlank()) {
            return verifyStandaloneBotCode(new StandaloneCodeVerifyRequest(req.code()), request, response);
        }
        if (!devLoginEnabled) {
            return verifyStandaloneBotCode(new StandaloneCodeVerifyRequest(req.code()), request, response);
        }
        Optional<CabinetPrincipal> opt = provisionService.verifyTelegramLoginCode(req.userRef(), req.code());
        if (opt.isEmpty()) {
            return ResponseEntity.status(401).body(Map.of("error", "Неверный или просроченный код"));
        }
        issueSessionCookies(request, response, opt.get());
        return ResponseEntity.ok(Map.of("ok", true, "principal", opt.get()));
    }

    /**
     * Local / staging quick login into any real salon from Pixie PostgreSQL.
     */
    @PostMapping("/api/cabinet/auth/dev-login")
    public ResponseEntity<?> devLogin(
            @RequestBody(required = false) DevLoginRequest req,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        if (!devLoginEnabled) {
            return ResponseEntity.status(403).body(Map.of("error", "Быстрый вход отключён в боевом режиме"));
        }
        long cid = (req != null && req.companyId() != null && req.companyId() > 0)
                ? req.companyId()
                : WorkspaceProvisionService.DEFAULT_SHOWCASE_COMPANY_ID;
        try {
            CabinetPrincipal principal = provisionService.provisionOrGetForCompany(cid, null, null, null);
            issueSessionCookies(request, response, principal);
            return ResponseEntity.ok(Map.of("ok", true, "principal", principal));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/api/cabinet/auth/logout")
    public Map<String, Object> logout(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = CabinetJwtFilter.extractCookie(request, CabinetJwtService.REFRESH_COOKIE_NAME);
        if (refreshToken != null) {
            try {
                sessionService.revokeByRefreshToken(refreshToken);
            } catch (Exception ex) {
                log.debug("Could not revoke refresh session on logout: {}", ex.getMessage());
            }
        }
        clearAuthCookies(request, response);
        return Map.of("ok", true);
    }

    @PostMapping("/api/cabinet/auth/logout-all")
    public ResponseEntity<?> logoutAll(
            @AuthenticationPrincipal CabinetPrincipal principal,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        if (principal == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Не авторизован"));
        }
        int revoked = sessionService.revokeAllForUser(principal.userId());
        clearAuthCookies(request, response);
        return ResponseEntity.ok(Map.of("ok", true, "revokedSessions", revoked));
    }

    @GetMapping("/api/cabinet/sessions")
    public ResponseEntity<?> listSessions(@AuthenticationPrincipal CabinetPrincipal principal) {
        if (principal == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Не авторизован"));
        }
        return ResponseEntity.ok(Map.of("sessions", sessionService.listActiveSessions(principal.userId())));
    }

    @GetMapping("/api/cabinet/me")
    public ResponseEntity<?> me(@AuthenticationPrincipal CabinetPrincipal principal) {
        if (principal == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Не авторизован"));
        }
        return ResponseEntity.ok(Map.of(
                "principal", principal,
                "showcaseSalons", devLoginEnabled ? provisionService.listShowcaseSalons() : List.of(),
                "devLoginEnabled", devLoginEnabled
        ));
    }

    private void issueSessionCookies(HttpServletRequest request, HttpServletResponse response, CabinetPrincipal principal) {
        String cPath = CabinetJwtFilter.resolveCookiePath(request);
        try {
            CabinetSessionService.IssuedSession s = sessionService.createSession(
                    principal,
                    request.getHeader("User-Agent"),
                    CabinetJwtFilter.resolveClientIp(request)
            );
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(
                    CabinetJwtService.ACCESS_COOKIE_NAME, s.accessToken(), s.accessTtlSeconds(), cPath));
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(
                    CabinetJwtService.REFRESH_COOKIE_NAME, s.refreshToken(), s.refreshTtlSeconds(), cPath));
            // Always clear legacy cookie so an older session can never shadow the new one
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(
                    CabinetJwtService.COOKIE_NAME, "", 0, cPath));
            if (!"/".equals(cPath)) {
                response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(CabinetJwtService.COOKIE_NAME, "", 0, "/"));
            }
        } catch (Exception ex) {
            // Safe fallback ONLY if V30 table isn't migrated yet in a local environment
            log.warn("Could not persist server-side session (falling back to stateless JWT cookie): {}", ex.getMessage());
            String token = jwtService.issueToken(principal);
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(
                    CabinetJwtService.ACCESS_COOKIE_NAME, "", 0, cPath));
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(
                    CabinetJwtService.REFRESH_COOKIE_NAME, "", 0, cPath));
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(
                    CabinetJwtService.COOKIE_NAME, token, jwtService.getTtlSeconds(), cPath));
        }
    }

    private void clearAuthCookies(HttpServletRequest request, HttpServletResponse response) {
        String cPath = CabinetJwtFilter.resolveCookiePath(request);
        response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(CabinetJwtService.ACCESS_COOKIE_NAME, "", 0, cPath));
        response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(CabinetJwtService.REFRESH_COOKIE_NAME, "", 0, cPath));
        response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(CabinetJwtService.COOKIE_NAME, "", 0, cPath));
        if (!"/".equals(cPath)) {
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(CabinetJwtService.ACCESS_COOKIE_NAME, "", 0, "/"));
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(CabinetJwtService.REFRESH_COOKIE_NAME, "", 0, "/"));
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(CabinetJwtService.COOKIE_NAME, "", 0, "/"));
        }
    }

    private String buildCookie(String name, String value, long maxAgeSeconds, String path) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(cookieSecure)
                .path(path)
                .maxAge(Duration.ofSeconds(Math.max(0L, maxAgeSeconds)))
                .sameSite("Lax")
                .build()
                .toString();
    }
}
