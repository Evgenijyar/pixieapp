package ru.pixie.cabinet.security;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

@Service
public class CabinetJwtService {

    private static final Logger log = LoggerFactory.getLogger(CabinetJwtService.class);
    public static final String JWT_ISSUER = "pixie-app";
    public static final String COOKIE_NAME = "pixie_cab_token";
    public static final String ACCESS_COOKIE_NAME = "pixie_cab_access";
    public static final String REFRESH_COOKIE_NAME = "pixie_cab_refresh";

    private final byte[] secretBytes;
    private final long ttlSeconds;
    private final ObjectMapper mapper = new ObjectMapper();

    public CabinetJwtService(
            @Value("${pixie.auth.jwt-secret:}") String configuredSecret,
            @Value("${pixie.auth.token-ttl-hours:72}") long ttlHours
    ) {
        if (configuredSecret != null && configuredSecret.trim().length() >= 32) {
            this.secretBytes = configuredSecret.trim().getBytes(StandardCharsets.UTF_8);
        } else {
            byte[] rnd = new byte[32];
            new SecureRandom().nextBytes(rnd);
            this.secretBytes = rnd;
            log.warn("pixie.auth.jwt-secret not configured or < 32 chars — generated ephemeral HS256 signing key (set JWT_SECRET in production!)");
        }
        this.ttlSeconds = Math.max(1L, ttlHours) * 3600L;
    }

    public String issueToken(CabinetPrincipal principal) {
        return issueTokenWithTtl(principal, ttlSeconds);
    }

    public String issueTokenWithTtl(CabinetPrincipal principal, long customTtlSeconds) {
        try {
            long now = Instant.now().getEpochSecond();
            long effectiveTtl = Math.max(60L, customTtlSeconds);
            Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("iss", JWT_ISSUER);
            payload.put("uid", principal.userId());
            payload.put("wid", principal.workspaceId());
            payload.put("cid", principal.companyId());
            payload.put("name", principal.displayName() == null ? "" : principal.displayName());
            payload.put("tg", principal.telegramUsername() == null ? "" : principal.telegramUsername());
            payload.put("iat", now);
            payload.put("exp", now + effectiveTtl);

            String h = base64Url(mapper.writeValueAsBytes(header));
            String p = base64Url(mapper.writeValueAsBytes(payload));
            String sig = base64Url(hmacSha256(secretBytes, (h + "." + p).getBytes(StandardCharsets.UTF_8)));
            return h + "." + p + "." + sig;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign JWT", e);
        }
    }

    public Optional<CabinetPrincipal> verifyToken(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        String[] parts = token.split("\\.");
        if (parts.length != 3) return Optional.empty();
        try {
            byte[] expectedSig = hmacSha256(secretBytes, (parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
            byte[] actualSig = Base64.getUrlDecoder().decode(parts[2]);
            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return Optional.empty();
            }
            JsonNode hdr = mapper.readTree(Base64.getUrlDecoder().decode(parts[0]));
            if (!"HS256".equals(hdr.path("alg").asText(""))) {
                return Optional.empty();
            }
            JsonNode node = mapper.readTree(Base64.getUrlDecoder().decode(parts[1]));
            String iss = node.path("iss").asText("");
            if (!iss.isEmpty() && !JWT_ISSUER.equals(iss)) {
                return Optional.empty();
            }
            long exp = node.path("exp").asLong(0);
            if (exp < Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            long uid = node.path("uid").asLong(0);
            long wid = node.path("wid").asLong(0);
            long cid = node.path("cid").asLong(0);
            if (uid <= 0 || wid <= 0 || cid <= 0) {
                return Optional.empty();
            }
            return Optional.of(new CabinetPrincipal(
                    uid,
                    wid,
                    cid,
                    node.path("name").asText(""),
                    node.path("tg").asText("")
            ));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /**
     * Verifies official Telegram Login Widget payload signature using SHA-256(botToken) as HMAC-SHA256 key.
     */
    public boolean verifyTelegramLoginWidget(Map<String, String> params, String botToken) {
        if (params == null || botToken == null || botToken.isBlank()) return false;
        String hash = params.get("hash");
        String authDateStr = params.get("auth_date");
        if (hash == null || hash.isBlank() || authDateStr == null) return false;
        try {
            long authDate = Long.parseLong(authDateStr);
            if (Math.abs(Instant.now().getEpochSecond() - authDate) > 86400L) {
                return false;
            }
            List<String> keys = new ArrayList<>();
            for (String k : params.keySet()) {
                if (!"hash".equals(k) && params.get(k) != null && !params.get(k).isEmpty()) {
                    keys.add(k);
                }
            }
            Collections.sort(keys);
            StringBuilder checkStr = new StringBuilder();
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) checkStr.append('\n');
                String k = keys.get(i);
                checkStr.append(k).append('=').append(params.get(k));
            }
            byte[] secretKey = MessageDigest.getInstance("SHA-256")
                    .digest(botToken.trim().getBytes(StandardCharsets.UTF_8));
            byte[] computed = hmacSha256(secretKey, checkStr.toString().getBytes(StandardCharsets.UTF_8));
            String hex = toHex(computed);
            return MessageDigest.isEqual(
                    hex.getBytes(StandardCharsets.US_ASCII),
                    hash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII)
            );
        } catch (Exception e) {
            return false;
        }
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }

    /**
     * Derives a server-bound URL-safe HMAC-SHA256 MAC (used to bind QR polling secrets to the originating browser).
     */
    public String hmacUrlSafe(String data) {
        try {
            return base64Url(hmacSha256(secretBytes, data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute HMAC", e);
        }
    }

    public boolean verifyHmacUrlSafe(String data, String providedMac) {
        if (data == null || providedMac == null || providedMac.isBlank()) return false;
        String expected = hmacUrlSafe(data);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII),
                providedMac.trim().getBytes(StandardCharsets.US_ASCII)
        );
    }

    private static byte[] hmacSha256(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
