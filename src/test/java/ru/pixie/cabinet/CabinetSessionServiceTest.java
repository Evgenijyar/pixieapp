package ru.pixie.cabinet;

import org.junit.jupiter.api.Test;
import ru.pixie.cabinet.security.CabinetJwtService;
import ru.pixie.cabinet.security.CabinetPrincipal;
import ru.pixie.cabinet.security.CabinetSessionService;

import static org.junit.jupiter.api.Assertions.*;

class CabinetSessionServiceTest {

    @Test
    void enforcesPerIpRateLimitForVariant2ACodeVerification() {
        CabinetJwtService jwt = new CabinetJwtService("0123456789abcdef0123456789abcdef", 72);
        CabinetSessionService svc = new CabinetSessionService(null, jwt, 60, 30);

        for (int i = 0; i < 10; i++) {
            assertEquals(java.util.Optional.empty(), svc.consumeBotLoginCode("123", "198.51.100.10"));
        }
        assertThrows(CabinetSessionService.RateLimitExceededException.class,
                () -> svc.consumeBotLoginCode("123", "198.51.100.10"));
        // Different IP must still be allowed
        assertEquals(java.util.Optional.empty(), svc.consumeBotLoginCode("123", "198.51.100.11"));

        // Global cross-IP circuit breaker stops distributed rotating-IP brute force
        for (int i = 0; i < 49; i++) {
            assertEquals(java.util.Optional.empty(), svc.consumeBotLoginCode("123", "203.0.113." + (i + 1)));
        }
        assertThrows(CabinetSessionService.RateLimitExceededException.class,
                () -> svc.consumeBotLoginCode("123", "203.0.113.200"));
    }

    @Test
    void issuesCustomShortTtlAccessJwtAndHashesRefreshTokensDeterministically() {
        CabinetJwtService jwt = new CabinetJwtService("0123456789abcdef0123456789abcdef", 72);
        CabinetPrincipal p = new CabinetPrincipal(10L, 20L, 302904L, "Malina", "malina_owner");
        String tok = jwt.issueTokenWithTtl(p, 1800L);
        var verified = jwt.verifyToken(tok);
        assertTrue(verified.isPresent());
        assertEquals(20L, verified.get().workspaceId());
        assertEquals(302904L, verified.get().companyId());

        String h1 = CabinetSessionService.sha256Hex("refresh-sample-token");
        String h2 = CabinetSessionService.sha256Hex("refresh-sample-token");
        assertEquals(64, h1.length());
        assertEquals(h1, h2);
        assertEquals("Chrome · Windows",
                CabinetSessionService.deriveDeviceLabel("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"));
        assertEquals("Safari · macOS",
                CabinetSessionService.deriveDeviceLabel("Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/605.1.15 Version/17.0 Safari/605.1.15"));
    }

    @Test
    void generatesValidQrSvgAndVerifiesServerBoundPollSecret() {
        CabinetJwtService jwt = new CabinetJwtService("0123456789abcdef0123456789abcdef", 72);
        String svg = CabinetSessionService.renderQrSvg("https://t.me/pixie_smartbot?start=qr_sampleToken1234567890");
        assertTrue(svg.startsWith("<svg "));
        assertTrue(svg.contains("</svg>"));
        assertTrue(svg.contains("<path "));

        String pollSecret = jwt.hmacUrlSafe("qrpoll:sampleToken1234567890");
        assertTrue(jwt.verifyHmacUrlSafe("qrpoll:sampleToken1234567890", pollSecret));
        assertFalse(jwt.verifyHmacUrlSafe("qrpoll:differentToken", pollSecret));
        assertFalse(jwt.verifyHmacUrlSafe("qrpoll:sampleToken1234567890", "tampered"));

        CabinetSessionService svc = new CabinetSessionService(null, jwt, 60, 30);
        // Tampered pollSecret must immediately return EXPIRED without touching DB
        var pollRes = svc.pollQrChallenge("sampleToken1234567890", "tampered");
        assertEquals("EXPIRED", pollRes.status());
        assertNull(pollRes.principal());

        // Ref-request rate limit blocks after 5 attempts per IP
        for (int i = 0; i < 5; i++) {
            svc.enforceRefRequestRateLimit("198.51.100.77");
        }
        assertThrows(CabinetSessionService.RateLimitExceededException.class,
                () -> svc.enforceRefRequestRateLimit("198.51.100.77"));
    }
}
