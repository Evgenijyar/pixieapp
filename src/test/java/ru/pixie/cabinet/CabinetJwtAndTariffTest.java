package ru.pixie.cabinet;

import org.junit.jupiter.api.Test;
import ru.pixie.cabinet.model.TariffCatalog;
import ru.pixie.cabinet.security.CabinetJwtService;
import ru.pixie.cabinet.security.CabinetPrincipal;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CabinetJwtAndTariffTest {

    @Test
    void issuesAndVerifiesJwtAndTelegramWidgetSignature() throws Exception {
        CabinetJwtService svc = new CabinetJwtService("0123456789abcdef0123456789abcdef", 24);
        CabinetPrincipal p = new CabinetPrincipal(10L, 20L, 302904L, "Malina_epill", "owner_krd");
        String tok = svc.issueToken(p);
        var parsed = svc.verifyToken(tok);
        assertTrue(parsed.isPresent());
        assertEquals(302904L, parsed.get().companyId());
        assertEquals(20L, parsed.get().workspaceId());

        // Verify valid Telegram Login Widget HMAC-SHA256
        String botToken = "123456:TEST_BOT_TOKEN";
        String authDate = String.valueOf(Instant.now().getEpochSecond());
        String checkString = "auth_date=" + authDate + "\nfirst_name=Анна\nid=998877\nusername=anna_salon";
        byte[] secret = MessageDigest.getInstance("SHA-256").digest(botToken.getBytes(StandardCharsets.UTF_8));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        byte[] digest = mac.doFinal(checkString.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));

        Map<String, String> params = new LinkedHashMap<>();
        params.put("id", "998877");
        params.put("first_name", "Анна");
        params.put("username", "anna_salon");
        params.put("auth_date", authDate);
        params.put("hash", hex.toString());

        assertTrue(svc.verifyTelegramLoginWidget(params, botToken));
        params.put("first_name", "Tampered");
        assertFalse(svc.verifyTelegramLoginWidget(params, botToken));
    }

    @Test
    void tariffCatalogHasThreeOfficialRussianPlans() {
        assertEquals(3, TariffCatalog.PLANS.size());
        var pulse = TariffCatalog.resolve("pulse");
        assertEquals("Пульс", pulse.nameRu());
        assertEquals(470, pulse.priceRubMonth());
        assertEquals(3, pulse.competitorsLimit());
        assertEquals(14, pulse.refreshIntervalDays());
        assertFalse(pulse.realtimeAlerts());
        assertFalse(pulse.csvExportEnabled());

        var rhythm = TariffCatalog.resolve("rhythm");
        assertEquals("Ритм", rhythm.nameRu());
        assertEquals(1470, rhythm.priceRubMonth());
        assertEquals(5, rhythm.competitorsLimit());
        assertEquals(7, rhythm.refreshIntervalDays());
        assertFalse(rhythm.realtimeAlerts());
        assertFalse(rhythm.csvExportEnabled());

        var horizon = TariffCatalog.resolve("horizon");
        assertEquals("Горизонт", horizon.nameRu());
        assertEquals(4750, horizon.priceRubMonth());
        assertEquals(10, horizon.competitorsLimit());
        assertEquals(25, horizon.servicesLimit());
        assertEquals(1, horizon.refreshIntervalDays());
        assertTrue(horizon.realtimeAlerts());
    }

    @Test
    void serviceNameMatcherRejectsUnrelatedZonesAndMatchesTrueEquivalents() {
        var usiki = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(1, "усики", "", "EPIL_WAX_BODY_FACE", 350.0);
        var areoly = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(2, "Ареолы", "", "EPIL_WAX_BODY_FACE", 350.0);
        var dorozhka = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(3, "Дорожка на животе", "", "EPIL_WAX_BODY_FACE", 300.0);
        var verhGuba = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(4, "Верхняя губа(усики)", "", "EPIL_WAX_BODY_FACE", 500.0);

        // Must NOT match areoly or dorozhka when no real match exists
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(usiki, java.util.List.of(areoly, dorozhka)).isEmpty());
        // Must match Верхняя губа(усики) even though price differs more than areoly
        var best = ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(usiki, java.util.List.of(areoly, dorozhka, verhGuba));
        assertTrue(best.isPresent());
        assertEquals(4L, best.get().id());

        // Arms half vs glutes vs arms 1/2
        var armsHalf = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(10, "руки до логтя", "", "EPIL_WAX_BODY_FACE", 800.0);
        var glutes = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(11, "Ягодицы", "", "EPIL_WAX_BODY_FACE", 800.0);
        var arms12 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(12, "Руки 1/2 ( воск )", "", "EPIL_WAX_BODY_FACE", 800.0);
        var armsFull = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(13, "Руки полностью", "", "EPIL_WAX_BODY_FACE", 1100.0);
        assertEquals(12L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(armsHalf, java.util.List.of(glutes, armsFull, arms12)).orElseThrow().id());
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(armsHalf, java.util.List.of(glutes, armsFull)).isEmpty());

        // Deep bikini must NOT match classic bikini
        var deepBik = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(20, "глубокое бикини", "", "EPIL_WAX_SUGAR_BIKINI", 1400.0);
        var classicBik = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(21, "Классическое бикини", "", "EPIL_WAX_SUGAR_BIKINI", 1300.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(deepBik, java.util.List.of(classicBik)).isEmpty());
    }

    @Test
    void addonOptionsAndIncludedHelpersAreConfiguredProperly() {
        assertEquals("1 февраля 2027 года", TariffCatalog.TEST_MODE_FREE_UNTIL);
        assertEquals("https://t.me/lowanger", TariffCatalog.SUPPORT_TELEGRAM_URL);
        assertEquals(2, TariffCatalog.INCLUDED_HELPERS.size());

        long helperCount = TariffCatalog.ADDONS.stream().filter(a -> "HELPER".equals(a.group())).count();
        assertEquals(3, helperCount);

        var hr = TariffCatalog.findAddon("helper_hr");
        assertNotNull(hr);
        assertEquals(3, hr.options().size());
        assertEquals(370, TariffCatalog.findAddonOption(hr, "intern").priceRub());
        assertEquals(770, TariffCatalog.findAddonOption(hr, "assistant").priceRub());
        assertEquals(1470, TariffCatalog.findAddonOption(hr, "advisor").priceRub());
        assertEquals(370, TariffCatalog.findAddonOption(hr, "unknown_key").priceRub());

        var horizon = TariffCatalog.findAddon("report_far_horizon");
        assertNotNull(horizon);
        assertEquals(670, TariffCatalog.findAddonOption(horizon, "15d").priceRub());
        assertEquals(1270, TariffCatalog.findAddonOption(horizon, "30d").priceRub());

        var secret = TariffCatalog.findAddon("report_secret_shopper");
        assertNotNull(secret);
        assertTrue(secret.requiresSalonPick());
    }

    @Test
    void pricingAutoMatchFallbackHandlesMiniAppManualUnmatchAndNewCompetitor() {
        // 1. After MiniApp onboarding: tracked_services populated (hasExplicitConfig=true), anchor_pairs empty
        assertTrue(ru.pixie.cabinet.service.CabinetAnalyticsService.shouldAutoMatchPricingCell(
                true, java.util.Map.of(), java.util.Set.of(), 198437L));

        // 2. Row has manual pairs for comp A & B, and user intentionally left comp C empty (C already in manual config)
        var manualForOwn = java.util.Map.of(198437L, 34090L, 200214L, 165089L);
        var manualComps = java.util.Set.of(198437L, 200214L, 203768L);
        assertFalse(ru.pixie.cabinet.service.CabinetAnalyticsService.shouldAutoMatchPricingCell(
                true, manualForOwn, manualComps, 198437L));
        assertFalse(ru.pixie.cabinet.service.CabinetAnalyticsService.shouldAutoMatchPricingCell(
                true, manualForOwn, manualComps, 203768L));

        // 3. Newly added competitor D (not in manualComps) gets auto-matched even on a manually edited row
        assertTrue(ru.pixie.cabinet.service.CabinetAnalyticsService.shouldAutoMatchPricingCell(
                true, manualForOwn, manualComps, 999999L));

        // 4. Another row selected in MiniApp that has not been manually edited yet still auto-matches all competitors
        assertTrue(ru.pixie.cabinet.service.CabinetAnalyticsService.shouldAutoMatchPricingCell(
                true, java.util.Map.of(), manualComps, 203768L));
    }
}
