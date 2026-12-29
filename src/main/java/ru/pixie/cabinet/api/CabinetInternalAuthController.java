package ru.pixie.cabinet.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ru.pixie.cabinet.security.CabinetPrincipal;
import ru.pixie.cabinet.security.CabinetSessionService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Service-to-service authentication API called by LineFlow (Telegram Bot) to issue
 * Variant 2A 6-digit PC login codes and 1-click Magic Links for verified Telegram users.
 * Protected by constant-time {@code X-Pixie-Api-Key} / {@code X-Pixie-Internal-Key} verification.
 */
@RestController
@RequestMapping("/api/cabinet/internal/auth")
public class CabinetInternalAuthController {

    public record IssueAuthReq(Long telegramChatId, Long workspaceId, Long companyId) {}
    public record ApproveQrReq(String token, Long telegramChatId) {}

    private final CabinetSessionService sessionService;
    private final String internalApiKey;
    private final String publicCabinetBaseUrl;

    public CabinetInternalAuthController(
            CabinetSessionService sessionService,
            @Value("${pixie.integration.api-key:}") String internalApiKey,
            @Value("${pixie.cabinet.public-url:http://127.0.0.1:8082/app}") String publicCabinetBaseUrl
    ) {
        this.sessionService = sessionService;
        this.internalApiKey = internalApiKey == null ? "" : internalApiKey.trim();
        this.publicCabinetBaseUrl = (publicCabinetBaseUrl == null ? "http://127.0.0.1:8082/app" : publicCabinetBaseUrl.trim())
                .replaceAll("/+$", "");
    }

    @PostMapping("/code")
    public ResponseEntity<?> issueLoginCode(
            @RequestHeader(value = "X-Pixie-Api-Key", required = false) String apiKey,
            @RequestHeader(value = "X-Pixie-Internal-Key", required = false) String internalHdr,
            @RequestHeader(value = "X-Api-Key", required = false) String fallbackKey,
            @RequestBody(required = false) IssueAuthReq req
    ) {
        ResponseEntity<?> authErr = checkApiKey(apiKey, internalHdr, fallbackKey);
        if (authErr != null) return authErr;
        if (req == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Требуется telegramChatId, workspaceId или companyId"));
        }

        Optional<CabinetPrincipal> opt = sessionService.findExistingPrincipal(
                req.telegramChatId(), req.workspaceId(), req.companyId());
        if (opt.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Личный кабинет для этого клиента ещё не создан"));
        }
        CabinetPrincipal p = opt.get();
        CabinetSessionService.IssuedBotCode issued = sessionService.issueBotLoginCode(
                p.userId(), p.workspaceId(), req.telegramChatId());
        String magicToken = sessionService.createMagicLinkToken(p.userId(), p.workspaceId());
        String magicUrl = publicCabinetBaseUrl + "/auth/magic?token=" + magicToken;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("code", issued.code());
        body.put("formattedCode", issued.formattedCode());
        body.put("expiresInMinutes", issued.expiresInMinutes());
        body.put("workspaceId", p.workspaceId());
        body.put("companyId", p.companyId());
        body.put("salonName", issued.salonName());
        body.put("cabinetUrl", publicCabinetBaseUrl);
        body.put("magicLinkUrl", magicUrl);
        return ResponseEntity.ok(body);
    }

    @PostMapping("/magic-link")
    public ResponseEntity<?> issueMagicLink(
            @RequestHeader(value = "X-Pixie-Api-Key", required = false) String apiKey,
            @RequestHeader(value = "X-Pixie-Internal-Key", required = false) String internalHdr,
            @RequestHeader(value = "X-Api-Key", required = false) String fallbackKey,
            @RequestBody(required = false) IssueAuthReq req
    ) {
        ResponseEntity<?> authErr = checkApiKey(apiKey, internalHdr, fallbackKey);
        if (authErr != null) return authErr;
        if (req == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Требуется telegramChatId, workspaceId или companyId"));
        }
        Optional<CabinetPrincipal> opt = sessionService.findExistingPrincipal(
                req.telegramChatId(), req.workspaceId(), req.companyId());
        if (opt.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Личный кабинет не найден"));
        }
        CabinetPrincipal p = opt.get();
        String token = sessionService.createMagicLinkToken(p.userId(), p.workspaceId());
        return ResponseEntity.ok(Map.of(
                "ok", true,
                "url", publicCabinetBaseUrl + "/auth/magic?token=" + token,
                "expiresInMinutes", CabinetSessionService.MAGIC_LINK_TTL_MINUTES,
                "workspaceId", p.workspaceId()
        ));
    }

    /**
     * Approves a desktop QR login challenge after the user opens {@code /start qr_<token>} in Telegram bot.
     */
    @PostMapping("/qr/approve")
    public ResponseEntity<?> approveQrLogin(
            @RequestHeader(value = "X-Pixie-Api-Key", required = false) String apiKey,
            @RequestHeader(value = "X-Pixie-Internal-Key", required = false) String internalHdr,
            @RequestHeader(value = "X-Api-Key", required = false) String fallbackKey,
            @RequestBody(required = false) ApproveQrReq req
    ) {
        ResponseEntity<?> authErr = checkApiKey(apiKey, internalHdr, fallbackKey);
        if (authErr != null) return authErr;
        if (req == null || req.token() == null || req.token().isBlank() || req.telegramChatId() == null || req.telegramChatId() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Требуются token и telegramChatId"));
        }
        CabinetSessionService.QrApproveResult res = sessionService.approveQrChallenge(req.token(), req.telegramChatId());
        return switch (res.status()) {
            case APPROVED -> ResponseEntity.ok(Map.of(
                    "ok", true,
                    "salonName", res.salonName() != null ? res.salonName() : "",
                    "workspaceId", res.workspaceId()
            ));
            case NO_CABINET -> ResponseEntity.status(404).body(Map.of(
                    "error", "Личный кабинет для этого Telegram-аккаунта ещё не создан. Сначала завершите настройку в Mini App."
            ));
            case EXPIRED -> ResponseEntity.status(410).body(Map.of(
                    "error", "QR-код уже устарел или использован. Обновите страницу входа на компьютере."
            ));
        };
    }

    private ResponseEntity<?> checkApiKey(String primary, String internalHdr, String fallback) {
        if (internalApiKey.isEmpty()) {
            return ResponseEntity.status(503).body(Map.of("error", "Internal API key is not configured"));
        }
        String supplied = (primary != null && !primary.isBlank()) ? primary.trim()
                : ((internalHdr != null && !internalHdr.isBlank()) ? internalHdr.trim()
                : (fallback != null ? fallback.trim() : ""));
        if (supplied.isEmpty() || !MessageDigest.isEqual(
                internalApiKey.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid internal API key"));
        }
        return null;
    }
}
