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

    @Test
    void serviceNameMatcherHandlesBarbershopsCosmetologyAndBeautyWithoutBreakingEpilation() {
        var M = ru.pixie.cabinet.service.ServiceNameMatcher.class;
        // --- BARBERSHOP ---
        // 1. Combo "Стрижка + борода" must match combo, NOT beard-only "Стрижка бороды"
        var barberCombo = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                101, "Комплекс Стрижка + борода", "Комплекс", "BARBER_COMBO", "BARBER", 2300.0);
        var beardOnly = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                102, "Стрижка бороды и усов", "Борода", "BARBER_COMBO", "BARBER", 1200.0);
        var compCombo = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                103, "Модельная стрижка + оформление бороды", "Комплекс", "BARBER_COMBO", "BARBER", 3500.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(barberCombo, java.util.List.of(beardOnly)).isEmpty());
        assertEquals(103L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(barberCombo, java.util.List.of(beardOnly, compCombo)).orElseThrow().id());

        // 2. Beard synonyms ("Архитектура бороды" <-> "Моделирование бороды" / "Оформление бороды ТОП БАРБЕР")
        var archBeard = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                104, "Архитектура бороды", "Борода", "BARBER_BEARD", "BARBER", 1400.0);
        var modelBeard = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                105, "Моделирование бороды ТОП БАРБЕР", "Борода", "BARBER_BEARD", "BARBER", 1600.0);
        assertEquals(105L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(archBeard, java.util.List.of(modelBeard)).orElseThrow().id());

        // 3. Buzz cut ("ПОД ОДНУ НАСАДКУ" <-> "Стрижка машинкой (одна насадка)")
        var buzzOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                106, "ПОД ОДНУ НАСАДКУ", "Мастер", "BARBER_BUZZ_CUT", "BARBER", 1300.0);
        var buzzComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                107, "Стрижка машинкой (одна насадка)", "Стрижки", "BARBER_BUZZ_CUT", "BARBER", 1400.0);
        assertEquals(107L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(buzzOwn, java.util.List.of(buzzComp)).orElseThrow().id());

        // 4. Father + son synonyms ("Папа + сын" <-> "Отец и сын"), NOT kids haircut
        var fatherSon = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                108, "Стрижка папа + сын", "Комплекс", "BARBER_COMBO", "BARBER", 3200.0);
        var kidsCut = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                109, "Детская стрижка", "Стрижки", "BARBER_KIDS", "BARBER", 1500.0);
        var otecSyn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                110, "Отец и сын", "Комплекс", "BARBER_COMBO", "BARBER", 3400.0);
        assertEquals(110L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(fatherSon, java.util.List.of(kidsCut, otecSyn)).orElseThrow().id());

        // 5. Camouflage head must NOT match camouflage beard
        var camoHead = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                111, "Камуфляж головы", "Камуфляж", "BARBER_CAMOUFLAGE", "BARBER", 1500.0);
        var camoBeard = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                112, "Камуфляж бороды", "Камуфляж", "BARBER_CAMOUFLAGE", "BARBER", 1000.0);
        var tonHead = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                113, "Тонировка головы", "Камуфляж", "BARBER_CAMOUFLAGE", "BARBER", 1400.0);
        assertEquals(113L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(camoHead, java.util.List.of(camoBeard, tonHead)).orElseThrow().id());
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(camoHead, java.util.List.of(camoBeard)).isEmpty());

        // --- COSMETOLOGY ---
        // 6. Cosmetology BPL phototherapy MUST NEVER match laser/wax epilation of the same body zone
        var bplFaceNeck = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                201, "Лицо+шея", "BPL(фототерапия)", "COSM_LASER_SKIN", "COSM", 15000.0);
        var laserEpilNeck = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                202, "Лазерная эпиляция (шея полностью)", "Лазер", "EPIL_LASER_BODY", "EPIL", 2150.0);
        var rfFaceNeck = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                203, "Микроигольчатый RF-лифтинг (лицо+шея)", "RF", "COSM_SMAS_RF", "COSM", 15000.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(bplFaceNeck, java.util.List.of(laserEpilNeck, rfFaceNeck)).isEmpty());

        // 7. Full hyperhidrosis procedure must NOT match per-unit Dysport (1 ед., 120 rub)
        var hyperFull = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                204, "Лечение гипергидроза", "Ботулинотерапия", "COSM_BOTULINUM", "COSM", 16500.0);
        var dysportUnit = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                205, "Диспорт 1 ед (лечение гипергидроза)", "Ботулинотерапия", "COSM_BOTULINUM", "COSM", 120.0);
        var hyperComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                206, "Лечение гипергидроза", "Ботулинотерапия", "COSM_BOTULINUM", "COSM", 18000.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(hyperFull, java.util.List.of(dysportUnit)).isEmpty());
        assertEquals(206L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(hyperFull, java.util.List.of(dysportUnit, hyperComp)).orElseThrow().id());

        // 8. Peeling back must NOT match Cleaning back even if category is "Чистки, пилинги"
        var peelBack = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                207, "Пилинг спины", "Пилинги", "COSM_PEELING", "COSM", 5500.0);
        var cleanBack = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                208, "Чистка спины лечебная HL", "Чистки, пилинги", "COSM_CLEANING_BACK", "COSM", 8000.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(peelBack, java.util.List.of(cleanBack)).isEmpty());

        // 9. SMAS legs must NOT match SMAS face, must match SMAS hips/legs
        var smasLegs = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                209, "SMAS-ЛИФТИНГ (НОГИ)", "SMAS", "COSM_SMAS_RF", "COSM", 40000.0);
        var smasFace = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                210, "SMAS лифтинг HIFU \"Лицо под ключ\"", "SMAS", "COSM_SMAS_RF", "COSM", 35000.0);
        var smasThighs = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                211, "SMAS лифтинг HIFU: бедра (до 900 линий)", "SMAS", "COSM_SMAS_RF", "COSM", 20000.0);
        assertEquals(211L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(smasLegs, java.util.List.of(smasFace, smasThighs)).orElseThrow().id());

        // --- BROWS / LASHES / NAILS / HAIR ---
        // 10. Lash volumes (2D != 5D) & lower lashes != upper lashes
        var lash2d = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                301, "Наращивание 2D", "Ресницы", "LASH_EXT_VOLUME", "LASH", 3900.0);
        var lash5d = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                302, "Наращивание ресниц 5D", "Ресницы", "LASH_EXT_VOLUME", "LASH", 4000.0);
        var lash2dRu = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                303, "Наращивание ресниц 2Д", "Ресницы", "LASH_EXT_VOLUME", "LASH", 3600.0);
        assertEquals(303L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(lash2d, java.util.List.of(lash5d, lash2dRu)).orElseThrow().id());
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(lash2d, java.util.List.of(lash5d)).isEmpty());

        // 11. Nails: manicure without coating != manicure with coating; sole != toes
        var manNoCoat = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                304, "Маникюр женский без покрытия", "Маникюр", "NAIL_MANICURE_CLEAN", "NAIL", 2000.0);
        var manWithCoat = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                305, "Маникюр с покрытием от Мастера", "Маникюр", "NAIL_MANICURE_GEL", "NAIL", 1800.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(manNoCoat, java.util.List.of(manWithCoat)).isEmpty());

        // 12. Hair: toning != highlighting ("Тонирование седины" != "Мелирование")
        var hairTone = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                306, "Тонирование седины", "Окрашивание", "HAIR_COLOR_SINGLE", "HAIR", 2500.0);
        var hairHigh = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                307, "Мелирование", "Окрашивание", "HAIR_COLOR_COMPLEX", "HAIR", 8000.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(hairTone, java.util.List.of(hairHigh)).isEmpty());
    }
}
