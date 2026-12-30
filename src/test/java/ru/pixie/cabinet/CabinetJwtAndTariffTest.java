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

        // 13. Legal disclaimers in parens must not break matching ("Диспорт 1 единица" <-> "Диспорт, 1 ед. (Окончательный выбор...)")
        var dysOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                401, "Диспорт 1 единица", "Ботулинотерапия", "COSM_BOTULINUM", "COSM", 120.0);
        var dysLegal = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                402, "Диспорт, 1 ед. (Окончательный выбор препарата происходит на консультации. В связи с чем указанная стоимость не является окончательной.)",
                "Ботулинотерапия", "COSM_BOTULINUM", "COSM", 130.0);
        assertEquals(402L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(dysOwn, java.util.List.of(dysLegal)).orElseThrow().id());

        // 14. Plasmotherapy matches "Плазма лица", NOT collagen/biorev
        var plasmaOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                403, "Плазмотерапия", "Аппаратные процедуры", "COSM_BIOREVITALIZATION", "COSM", 4500.0);
        var collagen = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                404, "Коллагенотерапия Нития (Nithya)", "КОЛЛАГЕН", "COSM_BIOREVITALIZATION", "COSM", 18000.0);
        var plasmaFace = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                405, "Плазма лица (1 пробирка)", "КРД ПЛАЗМОТЕРАПИЯ", "COSM_BIOREVITALIZATION", "COSM", 6000.0);
        assertEquals(405L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(plasmaOwn, java.util.List.of(collagen, plasmaFace)).orElseThrow().id());

        // 15. Nail removal: "Снятие чужого покрытия" matches "Снятие гель-лака"
        var remOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                406, "Снятие чужого покрытия", "ПЕДИКЮР", "NAIL_REMOVAL", "NAIL", 300.0);
        var remComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                407, "Снятие гель-лака", "Доп услуги", "NAIL_REMOVAL", "NAIL", 200.0);
        assertEquals(407L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(remOwn, java.util.List.of(remComp)).orElseThrow().id());

        // 16. Nail clean manicure with embedded price ("Профи маникюр женский без покрытия 2000" <-> "Маникюр")
        var cleanManOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                408, "Профи маникюр женский без покрытия 2000", "Маникюр", "NAIL_MANICURE_CLEAN", "NAIL", 2000.0);
        var cleanManComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                409, "Маникюр", "Маникюр", "NAIL_MANICURE_CLEAN", "NAIL", 1700.0);
        var coatedManComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                410, "Маникюр с покрытием от Мастера (будни)", "Маникюр", "NAIL_MANICURE_GEL", "NAIL", 1800.0);
        assertEquals(409L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(cleanManOwn, java.util.List.of(coatedManComp, cleanManComp)).orElseThrow().id());

        // 17. Lashes: "верх+низ" <-> "верхние+нижние", and correction after extension <-> intermediate correction
        var tintBothOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                411, "Окрашивание ресниц верх+низ", "Доп", "LASH_TINTING", "LASH", 500.0);
        var tintBothComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                412, "Окрашивание ресниц верхние+нижние", "Доп", "LASH_TINTING", "LASH", 500.0);
        assertEquals(412L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(tintBothOwn, java.util.List.of(tintBothComp)).orElseThrow().id());

        var corrOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                413, "Коррекция классика (до 14 дней после наращивания)", "VIP", "LASH_EXT_CORRECTION", "LASH", 2650.0);
        var corrComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                414, "Промежуточная коррекция классика - если ресницам до 14 дней", "Ресницы", "LASH_EXT_CORRECTION", "LASH", 1750.0);
        var fullExt = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                415, "Наращивание Классика", "VIP", "LASH_EXT_CLASSIC", "LASH", 2750.0);
        assertEquals(414L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(corrOwn, java.util.List.of(fullExt, corrComp)).orElseThrow().id());

        // 18. Holiday card "31.12" loses to regular service when regular exists, but works as fallback when alone
        var buzz = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                416, "Стрижка машинкой TOP BARBER", "Стрижки", "BARBER_BUZZ_CUT", "BARBER", 1300.0);
        var holBuzz = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                417, "(Мужская стрижка под машинку ТОП БАРБЕР) 31.12 Приоритетное бронирование времени", "СТРИЖКА", "BARBER_BUZZ_CUT", "BARBER", 2175.0);
        var regBuzz = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                418, "Мужская стрижка под машинку БАРБЕР", "СТРИЖКА", "BARBER_BUZZ_CUT", "BARBER", 1200.0);
        assertEquals(418L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(buzz, java.util.List.of(holBuzz, regBuzz)).orElseThrow().id());
        assertEquals(417L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(buzz, java.util.List.of(holBuzz)).orElseThrow().id());

        // 19. Epilation complex tier "1" must NEVER match unclassified cavitation/RF-massage "(1 зона)"
        var epilC1 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                501, "ЛЭ Комплекс №1", "Лазерная эпиляция Комплексы", "EPIL_LASER_COMPLEX", "EPIL", 3400.0);
        var cavit = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                502, "Кавитация + вакуумный RF-массаж (1 зона)", "Коррекция фигуры", null, null, 1890.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(epilC1, java.util.List.of(cavit)).isEmpty());

        // 20. Short lash names ("Led 1.5д", "Led уголки") must NOT match "1D LED" or "Коррекция классика"
        var led15 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                503, "Led 1.5д", "Led наращивание", "LASH_EXT_VOLUME", "LASH", 2200.0);
        var led1d = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                504, "1D LED", "Led наращивание", "LASH_EXT_CLASSIC", "LASH", 3000.0);
        var ledCorners = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                505, "Led уголки", "Led наращивание", "LASH_EXT_CORNERS", "LASH", 2000.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(led15, java.util.List.of(led1d)).isEmpty());
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(ledCorners, java.util.List.of(led1d)).isEmpty());

        // 21. Hair: "Total blonde" (Latin) != "Тонирование волос", "Полировка волос" != "Подравнивание волос"
        var totalBlondLat = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                506, "Окрашивание Total blonde на короткую длину волос", "Окрашивание", "HAIR_COLOR_COMPLEX", "HAIR", 6000.0);
        var toningShort = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                507, "Тонирование волос - короткие", "Окрашивание", "HAIR_COLOR_SINGLE", "HAIR", 4000.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(totalBlondLat, java.util.List.of(toningShort)).isEmpty());

        // 22. Female-default verticals (BROW/NAIL/EPIL): male-explicit must NOT match unmarked female-default
        var browSet = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                508, "BROW SET 3: осветление бровей + тонирование + коррекция", "Брови", "BROW_LIGHTENING", "BROW", 5000.0);
        var maleBrow = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                509, "Мужская коррекция бровей", "Брови", "BROW_MEN", "BROW", 1150.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(browSet, java.util.List.of(maleBrow)).isEmpty());

        // 23. Master grade soft tie-breaker: BASE matches BASE even if TOP price is closer; never drops match if grade differs
        var ownBaseCut = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                601, "МУЖСКАЯ СТРИЖКА", "Мастер", "BARBER_HAIRCUT_MEN", "BARBER", 2000.0);
        var compBaseCut = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                602, "Мужская стрижка БАРБЕР", "СТРИЖКА", "BARBER_HAIRCUT_MEN", "BARBER", 1300.0);
        var compProCut = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                603, "Мужская стрижка ПРО БАРБЕР", "СТРИЖКА", "BARBER_HAIRCUT_MEN", "BARBER", 1850.0);
        var compTopCut = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                604, "Мужская стрижка ТОП БАРБЕР", "СТРИЖКА", "BARBER_HAIRCUT_MEN", "BARBER", 2800.0);
        assertEquals(602L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(
                ownBaseCut, java.util.List.of(compTopCut, compProCut, compBaseCut)).orElseThrow().id());
        // If competitor only has TOP BARBER, still matches (never drops!)
        assertEquals(604L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(
                ownBaseCut, java.util.List.of(compTopCut)).orElseThrow().id());

        // 24. Minzdrav code cleanup ("А16.01.024. Пилинг век" <-> "Пилинг век")
        var mzOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                605, "А16.01.024. Пилинг век", "Уходовая косметология", "COSM_PEELING", "COSM", 2900.0);
        var mzComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                606, "Пилинг век", "Пилинги", "COSM_PEELING", "COSM", 2500.0);
        assertEquals(606L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(
                mzOwn, java.util.List.of(mzComp)).orElseThrow().id());

        // 25. Unified ranking: ranks services by confirmed competitor matches and deduplicates master grades (BASE first)
        var ownBase = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                701, "Мужская стрижка", "Мастер", "BARBER_HAIRCUT_MEN", "BARBER", 2000.0);
        var ownTop = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                702, "Мужская стрижка", "Бренд-мастер", "BARBER_HAIRCUT_MEN", "BARBER", 3000.0);
        var ownRare = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                703, "Анестезия акриол", "Доп", "BARBER_WAX", "BARBER", 500.0);
        var compMap = java.util.Map.of(
                10L, java.util.List.of(compBaseCut),
                20L, java.util.List.of(compProCut)
        );
        var ranked = ru.pixie.cabinet.service.ServiceNameMatcher.rankOwnServices(
                java.util.List.of(ownRare, ownTop, ownBase), compMap, java.util.Set.of("BARBER_HAIRCUT_MEN"));
        assertEquals(2, ranked.size()); // ownBase & ownTop deduplicated into 1 BASE representative
        assertEquals(701L, ranked.get(0).service().id()); // highest matches + BASE grade wins
        assertEquals(2, ranked.get(0).matchedCompsCount());
        assertEquals(703L, ranked.get(1).service().id());
        assertEquals(0, ranked.get(1).matchedCompsCount());

        // 26. Cyrillic Unicode \b in normalizeCosmText: "РФ лифтинг лица" <-> "RF-лифтинг лица", "1 единица" <-> "1 ед."
        var rfCyr = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                710, "РФ лифтинг лица", "Аппаратная косметология", "COSM_RF", "COSM", 5000.0);
        var rfLat = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                711, "RF-лифтинг лица", "Косметология", "COSM_RF", "COSM", 5200.0);
        assertEquals(711L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(rfCyr, java.util.List.of(rfLat)).orElseThrow().id());

        var dysUnit1 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                712, "Диспорт 1 единица", "Инъекции", "COSM_BOTOX", "COSM", 130.0);
        var dysUnit2 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                713, "Диспорт (1 ед.)", "Инъекции", "COSM_BOTOX", "COSM", 140.0);
        assertEquals(713L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(dysUnit1, java.util.List.of(dysUnit2)).orElseThrow().id());

        // 27. Cyrillic Unicode \b in extractComplexTier: "Комплекс 2 зоны" must NOT be falsely classified as Tier 2
        var epil2Zones = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                714, "Комплекс 2 зоны: подмышки + глубокое бикини", "Эпиляция", "EPIL_LASER_COMPLEX", "EPIL", 2500.0);
        var epilTier1SameZones = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                715, "Комплекс 1: подмышки + глубокое бикини", "Эпиляция", "EPIL_LASER_COMPLEX", "EPIL", 2400.0);
        assertEquals(715L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(epil2Zones, java.util.List.of(epilTier1SameZones)).orElseThrow().id());

        // 28. Minzdrav consultation code B01.008.001 stripped properly
        var bCodeOwn = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                716, "B01.008.001 Прием врача-косметолога", "Консультации", "COSM_CONSULT", "COSM", 1500.0);
        var bCodeComp = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                717, "Прием врача-косметолога", "Консультации", "COSM_CONSULT", "COSM", 1600.0);
        assertEquals(717L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(bCodeOwn, java.util.List.of(bCodeComp)).orElseThrow().id());

        // 29. selectDiverseTopServices: matched (>0) services ALWAYS win over 0-match services even with distinct canonical_code
        var m1 = new ru.pixie.cabinet.service.ServiceNameMatcher.RankedService(
                new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(801, "Услуга A1", "", "CODE_A", "EPIL", 1000.0), 3, java.util.Map.of(), true, 2);
        var m2 = new ru.pixie.cabinet.service.ServiceNameMatcher.RankedService(
                new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(802, "Услуга A2", "", "CODE_A", "EPIL", 1100.0), 2, java.util.Map.of(), false, 2);
        var z1 = new ru.pixie.cabinet.service.ServiceNameMatcher.RankedService(
                new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(803, "Услуга B0", "", "CODE_B", "EPIL", 1200.0), 0, java.util.Map.of(), false, 2);
        var diverse = ru.pixie.cabinet.service.ServiceNameMatcher.selectDiverseTopServices(java.util.List.of(m1, m2, z1), 2);
        assertEquals(2, diverse.size());
        assertEquals(801L, diverse.get(0).service().id());
        assertEquals(802L, diverse.get(1).service().id()); // matched A2 wins over 0-match B0!

        // 30. rankOwnServices deduplicates grade words inside service names too ("Мужская стрижка БАРБЕР" vs "Мужская стрижка ТОП БАРБЕР")
        var cutBarber = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                810, "Мужская стрижка БАРБЕР", "СТРИЖКА", "BARBER_HAIRCUT_MEN", "BARBER", 1500.0);
        var cutTopBarber = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(
                811, "Мужская стрижка ТОП БАРБЕР", "СТРИЖКА", "BARBER_HAIRCUT_MEN", "BARBER", 2200.0);
        var rankedGradeDedup = ru.pixie.cabinet.service.ServiceNameMatcher.rankOwnServices(
                java.util.List.of(cutTopBarber, cutBarber), compMap, java.util.Set.of("BARBER_HAIRCUT_MEN"));
        assertEquals(1, rankedGradeDedup.size());
        assertEquals(810L, rankedGradeDedup.get(0).service().id());

        // 31. rankOwnServices must NEVER collapse distinct tiers (S/M/L), epilation methods (wax/sugar), lash volumes (1.5D/5D), or quantities (300/600)
        var cS = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(901, "комплекс S", "", "EPIL_WAX_COMPLEX", "EPIL", 1500.0);
        var cM = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(902, "комплекс M", "", "EPIL_WAX_COMPLEX", "EPIL", 2200.0);
        var cL = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(903, "комплекс L", "", "EPIL_WAX_COMPLEX", "EPIL", 2800.0);
        var waxBik = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(904, "Воск глубокое бикини", "", "EPIL_WAX_SUGAR_BIKINI", "EPIL", 1400.0);
        var sugBik = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(905, "Шугаринг глубокое бикини", "", "EPIL_WAX_SUGAR_BIKINI", "EPIL", 1500.0);
        var lash15 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(906, "Наращивание 1.5D", "", "LASH_EXT_VOLUME", "LASH", 2300.0);
        var lash5 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(907, "Наращивание 5D", "", "LASH_EXT_VOLUME", "LASH", 3500.0);
        var smas300 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(908, "SMAS-лифтинг 300 линий", "", "COSM_SMAS", "COSM", 15000.0);
        var smas600 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(909, "SMAS-лифтинг 600 линий", "", "COSM_SMAS", "COSM", 28000.0);
        var noCollapse = ru.pixie.cabinet.service.ServiceNameMatcher.rankOwnServices(
                java.util.List.of(cS, cM, cL, waxBik, sugBik, lash15, lash5, smas300, smas600),
                java.util.Map.of(), java.util.Set.of());
        assertEquals(9, noCollapse.size());

        // 32. extractMasterGrade must NOT misclassify product/procedure words as master grades
        assertEquals(0, ru.pixie.cabinet.service.ServiceNameMatcher.extractMasterGrade("Маникюр + глянцевый топ", "Ногти"));
        assertEquals(0, ru.pixie.cabinet.service.ServiceNameMatcher.extractMasterGrade("Профилактика старения кожи", "Косметология"));
        assertEquals(0, ru.pixie.cabinet.service.ServiceNameMatcher.extractMasterGrade("Мастер-класс по макияжу", "Обучение"));
        assertEquals(0, ru.pixie.cabinet.service.ServiceNameMatcher.extractMasterGrade("Базовое покрытие ногтей", "Маникюр"));
        assertEquals(0, ru.pixie.cabinet.service.ServiceNameMatcher.extractMasterGrade("Премиум уход за лицом", "Уход"));
        assertEquals(4, ru.pixie.cabinet.service.ServiceNameMatcher.extractMasterGrade("Мужская стрижка ТОП БАРБЕР", "Стрижки"));
        assertEquals(3, ru.pixie.cabinet.service.ServiceNameMatcher.extractMasterGrade("Мужская стрижка ПРО БАРБЕР", "Стрижки"));
        assertEquals(2, ru.pixie.cabinet.service.ServiceNameMatcher.extractMasterGrade("Мужская стрижка БАРБЕР", "Стрижки"));

        // 33. "Микроигольчатый RF" <-> "Игольчатый РФ" (no "микромикроигольчатый" corruption) & "Лазер лобка" != "Лазер лба"
        var micRf1 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(910, "Микроигольчатый RF лица", "Косметология", "COSM_RF", "COSM", 12000.0);
        var micRf2 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(911, "Игольчатый РФ лица", "Косметология", "COSM_RF", "COSM", 11500.0);
        assertEquals(911L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(micRf1, java.util.List.of(micRf2)).orElseThrow().id());

        var pubis = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(912, "Фотоомоложение лобка", "Косметология", "COSM_PHOTO", "COSM", 4000.0);
        var forehead = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(913, "Фотоомоложение лба", "Косметология", "COSM_PHOTO", "COSM", 3500.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(pubis, java.util.List.of(forehead)).isEmpty());

        // 34. "11 ед" must NOT be flagged as per-unit (1 ед.), while "1 ед." IS
        var botox11 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(914, "Диспорт 11 ед", "Инъекции", "COSM_BOTOX", "COSM", 1500.0);
        var botox1 = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(915, "Диспорт 1 ед.", "Инъекции", "COSM_BOTOX", "COSM", 140.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(botox11, java.util.List.of(botox1)).isEmpty());

        // 35. Brow service inside combined "Брови и ресницы" category must NOT be hijacked into LASH cluster
        var browInCombined = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(916, "Коррекция бровей", "Брови и ресницы", "BROW_CORRECTION", "BROW", 900.0);
        var browPure = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(917, "Коррекция бровей", "Брови", "BROW_CORRECTION", "BROW", 1000.0);
        assertEquals(917L, ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(browInCombined, java.util.List.of(browPure)).orElseThrow().id());

        // 36. "Стрижка бороды + окантовка" is beard-only, NOT full haircut + beard combo
        var beardPlusEdge = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(918, "Стрижка бороды + окантовка", "Борода", "BARBER_BEARD", "BARBER", 1200.0);
        var fullCombo = new ru.pixie.cabinet.service.ServiceNameMatcher.Candidate(919, "Мужская стрижка + моделирование бороды", "Комплекс", "BARBER_COMBO", "BARBER", 2900.0);
        assertTrue(ru.pixie.cabinet.service.ServiceNameMatcher.findBestMatch(beardPlusEdge, java.util.List.of(fullCombo)).isEmpty());
    }
}
