package ru.pixie.cabinet.service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Domain-aware name/zone/method service matcher used on top of {@code canonical_code} / {@code cluster_code} groups.
 * <ul>
 *   <li>Preserves strict anatomical zone isolation for epilation ({@code EPIL}).</li>
 *   <li>Prevents cross-cluster contamination (e.g. cosmetology phototherapy matched with wax/laser epilation).</li>
 *   <li>Separates incompatible formats: per-unit (1 ед./всп./шт.) vs full procedure, subscriptions vs single visits,
 *       combos vs single services, men vs women when both specify gender.</li>
 *   <li>Supports vertical-specific synonym normalization for barbershops, cosmetology, brows/lashes, nails and hair.</li>
 * </ul>
 */
public final class ServiceNameMatcher {

    public record Candidate(long id, String name, String category, String canonicalCode, String clusterCode, Double price) {
        public Candidate(long id, String name, String category, String canonicalCode, Double price) {
            this(id, name, category, canonicalCode, deriveCluster(canonicalCode), price);
        }
    }

    private static final double MIN_MATCH_SCORE = 0.45;
    private static final double MAX_PRICE_RATIO = 8.0;

    private static final Pattern NON_WORD = Pattern.compile("[^a-zа-я0-9/]+");

    private static final Set<String> STOP_WORDS = Set.of(
            "воск", "шугаринг", "сахар", "лазер", "лазерн", "эпиляция", "депиляция", "ваксинг",
            "нитью", "нить", "зона", "зоны", "женск", "мужск", "услуга", "процедура",
            "мастер", "мастера", "топ", "top", "pro", "про", "vip", "вип", "expert", "эксперт",
            "барбер", "barber", "стилист", "стилиста", "бренд", "старший", "ведущий", "основатель",
            "категория", "категории", "сети", "акция", "по", "на", "и", "в", "с", "для", "от", "до", "у", "из"
    );

    /**
     * Distinct anatomical zones for EPILATION (EPIL cluster).
     * Never applied as a free 1.0 score booster to non-epilation verticals (COSM, NAIL, BARBER, HAIR, etc.).
     */
    private static final Map<String, List<String>> EPIL_ZONE_TAGS = new LinkedHashMap<>();
    static {
        EPIL_ZONE_TAGS.put("USIKI", List.of("усик", "верхн губа", "верхняя губа", "над губой", "губа"));
        EPIL_ZONE_TAGS.put("BAKI", List.of("бакенбард", "баки"));
        EPIL_ZONE_TAGS.put("CHIN", List.of("подбородок", "подбородк"));
        EPIL_ZONE_TAGS.put("CHEEKS", List.of("щек", "щёк"));
        EPIL_ZONE_TAGS.put("NOSE_EARS", List.of("нос", "уш", "ушей", "полость носа"));
        EPIL_ZONE_TAGS.put("FACE_FULL", List.of("лицо полн", "лицо целиком", "все лицо", "всё лицо"));
        EPIL_ZONE_TAGS.put("AREOLA", List.of("ареол", "ореол", "соск"));
        EPIL_ZONE_TAGS.put("BELLY_LINE", List.of("дорожк", "белая линия", "белой линии"));
        EPIL_ZONE_TAGS.put("BELLY", List.of("живот"));
        EPIL_ZONE_TAGS.put("BACK_LOWER", List.of("поясниц", "крестц"));
        EPIL_ZONE_TAGS.put("BACK", List.of("спин"));
        EPIL_ZONE_TAGS.put("GLUTES", List.of("ягодиц", "попа", "межъягодич"));
        EPIL_ZONE_TAGS.put("ARMS_HALF", List.of("до локт", "до логт", "рук 1/2", "руки 1/2", "половин рук", "предплеч", "выше локт"));
        EPIL_ZONE_TAGS.put("ARMS_FULL", List.of("рук полн", "руки полн", "руки целиком"));
        EPIL_ZONE_TAGS.put("LEGS_HALF", List.of("голен", "бедр", "бёдр", "ног 1/2", "ноги 1/2", "до колен"));
        EPIL_ZONE_TAGS.put("LEGS_FULL", List.of("ног полн", "ноги полн", "ноги целиком"));
        EPIL_ZONE_TAGS.put("BIKINI_DEEP", List.of("глубок бикин", "бикини глубок", "тотальн бикин", "бикини тотальн", "бразильск"));
        EPIL_ZONE_TAGS.put("BIKINI_CLASSIC", List.of("классич бикин", "бикини классич", "классик бикин", "бикини классик", "по линии бель", "по нижнему бель"));
        EPIL_ZONE_TAGS.put("ARMPITS", List.of("подмыш"));
        EPIL_ZONE_TAGS.put("NECK", List.of("шея", "шеи"));
        EPIL_ZONE_TAGS.put("CHEST", List.of("груд", "декольте"));
        EPIL_ZONE_TAGS.put("FINGERS", List.of("пальц", "кисти", "стоп"));
    }

    /**
     * Cosmetology methods (extracted from name + category) to prevent matching unrelated procedures
     * on the same body zone (e.g. BPL phototherapy vs RF-lifting vs peeling vs microcurrents).
     */
    private static final Map<String, List<String>> COSM_METHODS = new LinkedHashMap<>();
    static {
        COSM_METHODS.put("CLEANING", List.of("чистк", "атравматич"));
        COSM_METHODS.put("PEELING", List.of("пилинг", "peel", "prx", "biorepeel", "биорепил", "джеснер", "миндальн", "ретино", "желт пилинг", "салицил", "азелаин", "tca"));
        COSM_METHODS.put("SMAS", List.of("smas", "смас", "hifu", "ultraformer", "ulthera"));
        COSM_METHODS.put("RF", List.of("rf", "рф", "микроигольчат", "игольчат", "vivace", "morpheus", "scarlet", "термолифтинг"));
        COSM_METHODS.put("PHOTO_IPL", List.of("ipl", "bpl", "bbl", "фотоомолож", "фототерап", "фотодинамич", "фотокоррекц", "heleo", "revixan", "m22", "м22", "lumecca"));
        COSM_METHODS.put("LASER_RESURF", List.of("шлифовк", "фракцион", "co2", "со2", "fotona", "неодимов", "лазерн омолож", "карбонов", "пигментац лаз"));
        COSM_METHODS.put("MICROCURRENTS", List.of("микроток", "фонофорез", "дарсонвал", "гальваник"));
        COSM_METHODS.put("CARBOXY", List.of("карбокси"));
        COSM_METHODS.put("BOTOX", List.of("ботокс", "диспорт", "ксеомин", "миотокс", "релатокс", "ботулакс", "гипергидроз", "ботулин"));
        COSM_METHODS.put("BIOREV", List.of("биоревитал", "мезотерап", "коллаген", "коллост", "collost", "новокутан", "novacutan", "профайло", "profhilo", "мезовартон", "мезоксантин", "полинуклеотид", "экзосом", "плазмотерап", "prp"));
        COSM_METHODS.put("FILLER", List.of("филлер", "контурн пластик", "увеличен губ", "аугментац", "stylage", "стилаж", "juvederm", "ювидерм", "belotero", "белотеро", "radiesse", "радиесс", "elravie", "neuramis", "нейрамис"));
        COSM_METHODS.put("LIPOLYTIC", List.of("липолитик", "липолитическ"));
        COSM_METHODS.put("REMOVAL", List.of("новообразован", "папиллом", "бородавк", "невус", "родинк", "кератом", "ксантелазм", "гигром"));
        COSM_METHODS.put("MASK_CARE", List.of("альгинат", "маск", "уход за лиц", "уходов"));
        COSM_METHODS.put("MASSAGE", List.of("массаж"));
    }

    /**
     * Cosmetology anatomical zones (used strictly WITHIN matching cosmetology methods).
     */
    private static final Map<String, List<String>> COSM_ZONES = new LinkedHashMap<>();
    static {
        COSM_ZONES.put("FACE", List.of("лиц"));
        COSM_ZONES.put("NECK", List.of("шея", "шеи", "шею"));
        COSM_ZONES.put("DECOLLETE", List.of("декольте", "груд"));
        COSM_ZONES.put("EYES", List.of("глаз", "век", "периорбитал"));
        COSM_ZONES.put("LIPS", List.of("губ"));
        COSM_ZONES.put("CHIN", List.of("подбород"));
        COSM_ZONES.put("CHEEKS", List.of("щек", "щёк", "скул", "брыл"));
        COSM_ZONES.put("NOSE", List.of("нос"));
        COSM_ZONES.put("FOREHEAD", List.of("лоб", "межбров"));
        COSM_ZONES.put("BACK", List.of("спин"));
        COSM_ZONES.put("BELLY", List.of("живот"));
        COSM_ZONES.put("GLUTES", List.of("ягодиц"));
        COSM_ZONES.put("LEGS", List.of("ног", "бедр", "бёдр", "голен", "колен"));
        COSM_ZONES.put("ARMS", List.of("рук", "кист", "предплеч"));
        COSM_ZONES.put("FLANKS", List.of("бока", "боков"));
        COSM_ZONES.put("BODY", List.of("тел"));
        COSM_ZONES.put("INTIMATE", List.of("интимн"));
    }

    private ServiceNameMatcher() {}

    public static String deriveCluster(String canonicalCode) {
        if (canonicalCode == null || canonicalCode.isBlank()) return null;
        String up = canonicalCode.toUpperCase(Locale.ROOT);
        if (up.startsWith("EPIL_")) return "EPIL";
        if (up.startsWith("BARBER_")) return "BARBER";
        if (up.startsWith("COSM_")) return "COSM";
        if (up.startsWith("HAIR_")) return "HAIR";
        if (up.startsWith("NAIL_")) return "NAIL";
        if (up.startsWith("BROW_")) return "BROW";
        if (up.startsWith("LASH_")) return "LASH";
        if (up.startsWith("MASSAGE_")) return "MASSAGE";
        if (up.startsWith("PMU_")) return "PMU";
        if (up.startsWith("PODO_")) return "PODO";
        if (up.startsWith("MAKEUP_")) return "MAKEUP";
        return null;
    }

    public static Optional<Candidate> findBestMatch(Candidate own, List<Candidate> candidates) {
        if (own == null || candidates == null || candidates.isEmpty()) return Optional.empty();
        double ownPrice = own.price() == null ? 0.0 : own.price();
        boolean ownHoliday = isHolidaySurcharge(own.name());

        Candidate best = null;
        double bestScore = 0.0;
        double bestPriceDiff = Double.MAX_VALUE;

        for (Candidate c : candidates) {
            if (c == null || c.name() == null || c.name().isBlank()) continue;
            double sc = similarity(own, c);
            if (sc < MIN_MATCH_SCORE) continue;

            // Penalize holiday surcharge duplicates (e.g. "31.12 Приоритетное бронирование времени")
            // unless the own service is also a holiday slot
            double effectiveScore = (!ownHoliday && isHolidaySurcharge(c.name())) ? Math.max(0.0, sc - 0.12) : sc;
            if (effectiveScore < MIN_MATCH_SCORE) continue;

            double pDiff = (ownPrice > 0 && c.price() != null && c.price() > 0)
                    ? Math.abs(c.price() - ownPrice) / Math.max(ownPrice, c.price())
                    : 1.0;

            if (best == null
                    || effectiveScore > bestScore + 0.06
                    || (Math.abs(effectiveScore - bestScore) <= 0.06 && pDiff < bestPriceDiff)) {
                best = c;
                bestScore = effectiveScore;
                bestPriceDiff = pDiff;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Two-stage matching: tries the narrow {@code canonical_code} pool first, and if no valid match
     * is found there, falls back to the competitor's full catalog (where cross-cluster isolation inside
     * {@link #similarity} strictly keeps matches within the same cluster or unclassified services).
     */
    public static Optional<Candidate> findBestMatchWithFallback(
            Candidate own,
            List<Candidate> canonicalPool,
            List<Candidate> fullCatalog
    ) {
        if (canonicalPool != null && !canonicalPool.isEmpty()) {
            Optional<Candidate> exact = findBestMatch(own, canonicalPool);
            if (exact.isPresent()) return exact;
        }
        if (fullCatalog != null && !fullCatalog.isEmpty()) {
            return findBestMatch(own, fullCatalog);
        }
        return Optional.empty();
    }

    public static double similarity(Candidate a, Candidate b) {
        if (a == null || b == null) return 0.0;
        String rawA = a.name() == null ? "" : a.name();
        String rawB = b.name() == null ? "" : b.name();
        String na = normalizeText(rawA);
        String nb = normalizeText(rawB);
        if (na.isEmpty() || nb.isEmpty()) return 0.0;

        String clA = effectiveCluster(a);
        String clB = effectiveCluster(b);

        // 0. Hard cross-cluster isolation (e.g. COSM must NEVER match EPIL, NAIL must NEVER match COSM, BROW != LASH)
        if (clA != null && clB != null && !clA.equals(clB)) {
            return 0.0;
        }
        String cluster = clA != null ? clA : clB;

        // 0b. Price sanity guard (e.g. 1 unit of Dysport 110 rub vs full hyperhidrosis 16500 rub)
        if (a.price() != null && a.price() > 0 && b.price() != null && b.price() > 0) {
            double hi = Math.max(a.price(), b.price());
            double lo = Math.min(a.price(), b.price());
            if (hi / lo >= MAX_PRICE_RATIO) {
                return 0.0;
            }
        }

        // 0c. Format / unit / subscription / gender consistency checks
        if (isPerUnit(rawA) != isPerUnit(rawB)) return 0.0;
        if (isSubscription(rawA) != isSubscription(rawB)) return 0.0;
        String gA = extractGender(rawA, a.category());
        String gB = extractGender(rawB, b.category());
        if (gA != null && gB != null && !gA.equals(gB)) {
            return 0.0;
        }

        // Exact normalized name match (after safety guards above!)
        if (na.equals(nb)) {
            // In cosmetology, identical short zone name like "Лицо" or "Щёки" MUST still check category/method!
            if ("COSM".equals(cluster)) {
                Set<String> mA = extractCosmMethods(rawA, a.category());
                Set<String> mB = extractCosmMethods(rawB, b.category());
                if (!mA.isEmpty() && !mB.isEmpty() && mA.stream().noneMatch(mB::contains)) {
                    return 0.0;
                }
                if (mA.isEmpty() != mB.isEmpty() && isBareZoneName(na)) {
                    return 0.0;
                }
            }
            return 1.0;
        }

        // 1. EPILATION-SPECIFIC PIPELINE (preserved 100% intact for EPIL cluster!)
        if ("EPIL".equals(cluster)) {
            return epilationSimilarity(rawA, rawB, na, nb);
        }

        // 2. COSMETOLOGY-SPECIFIC PIPELINE
        if ("COSM".equals(cluster)) {
            return cosmetologySimilarity(a, b, rawA, rawB, na, nb);
        }

        // 3. BARBERSHOP-SPECIFIC PIPELINE
        if ("BARBER".equals(cluster)) {
            return barberSimilarity(rawA, rawB, na, nb);
        }

        // 4. NAILS-SPECIFIC PIPELINE
        if ("NAIL".equals(cluster)) {
            return nailSimilarity(rawA, rawB, na, nb);
        }

        // 5. BROWS / LASHES-SPECIFIC PIPELINE
        if ("BROW".equals(cluster) || "LASH".equals(cluster)) {
            return browLashSimilarity(rawA, rawB, na, nb);
        }

        // 5b. HAIR-SPECIFIC GUARD (prevent suffix-only false hits like "тонирование" <-> "мелирование")
        if ("HAIR".equals(cluster)) {
            return hairSimilarity(na, nb);
        }

        // 6. GENERAL BEAUTY (MASSAGE, PMU, PODO, MAKEUP, unclassified)
        // Guard against unclassified epilation colliding with unclassified non-epilation
        if (hasEpilKeywords(rawA, a.category()) != hasEpilKeywords(rawB, b.category())) {
            return 0.0;
        }
        return generalSimilarity(na, nb);
    }

    // =========================================================================
    // 1. EPILATION (strictly preserved original zone logic + raw '+' complex fix)
    // =========================================================================
    private static double epilationSimilarity(String rawA, String rawB, String na, String nb) {
        // Guard against "неглубокое бикини" falsely matching "глубокое бикини"
        Set<String> za = extractEpilZones(na);
        Set<String> zb = extractEpilZones(nb);
        if (!za.isEmpty() && !zb.isEmpty()) {
            boolean anyOverlap = za.stream().anyMatch(zb::contains);
            if (!anyOverlap) {
                return 0.0;
            }
        } else if (za.isEmpty() != zb.isEmpty()) {
            if (!isComplex(rawA, na) && !isComplex(rawB, nb)) {
                return 0.0;
            }
        }

        // Complex tier consistency (S/mini/1 vs M/standard/2 vs L/maxi/3)
        int tierA = extractComplexTier(rawA, na);
        int tierB = extractComplexTier(rawB, nb);
        if (tierA > 0 && tierB > 0) {
            if (tierA == tierB) return 0.90;
            return 0.15;
        }

        // Full vs half/partial conflict check
        boolean fullA = na.contains("полн") || na.contains("целиком");
        boolean halfA = na.contains("1/2") || na.contains("до локт") || na.contains("до логт") || na.contains("до колен") || na.contains("голен") || na.contains("бедр");
        boolean fullB = nb.contains("полн") || nb.contains("целиком");
        boolean halfB = nb.contains("1/2") || nb.contains("до локт") || nb.contains("до логт") || nb.contains("до колен") || nb.contains("голен") || nb.contains("бедр");
        if ((fullA && halfB && !fullB) || (fullB && halfA && !fullA)) {
            return 0.0;
        }

        if (!za.isEmpty() && !zb.isEmpty()) {
            long inter = za.stream().filter(zb::contains).count();
            long union = za.size() + zb.size() - inter;
            double zoneJaccard = union > 0 ? (double) inter / union : 0.0;
            double tokenSim = tokenDice(na, nb);
            return Math.min(1.0, 0.55 * zoneJaccard + 0.45 * Math.max(zoneJaccard, tokenSim));
        }

        return generalSimilarity(na, nb);
    }

    // =========================================================================
    // 2. COSMETOLOGY (method-first + zone consistency + category context)
    // =========================================================================
    private static double cosmetologySimilarity(Candidate a, Candidate b, String rawA, String rawB, String na, String nb) {
        Set<String> mA = extractCosmMethods(rawA, a.category());
        Set<String> mB = extractCosmMethods(rawB, b.category());

        // Method check: two cosmetology services with known, disjoint methods must NEVER match
        if (!mA.isEmpty() && !mB.isEmpty()) {
            boolean methodOverlap = mA.stream().anyMatch(mB::contains);
            if (!methodOverlap) {
                return 0.0;
            }
        } else if ((mA.isEmpty() != mB.isEmpty()) && (isBareZoneName(na) || isBareZoneName(nb))) {
            // Bare zone name like "Лицо" without method confirmation must not blindly match a specific procedure
            return 0.0;
        }

        // Zone consistency inside cosmetology (e.g. SMAS legs != SMAS face; cleaning back != cleaning face)
        Set<String> zA = extractCosmZones(na);
        Set<String> zB = extractCosmZones(nb);
        if (!zA.isEmpty() && !zB.isEmpty()) {
            boolean zoneOverlap = zA.stream().anyMatch(zB::contains);
            if (!zoneOverlap) {
                return 0.0;
            }
        } else if (zA.isEmpty() != zB.isEmpty()) {
            // If one explicitly targets a non-face body zone (legs, arms, belly, glutes, back, flanks, intimate)
            // and the other doesn't specify it, do not match (e.g. RF body vs RF face)
            Set<String> nonEmpty = zA.isEmpty() ? zB : zA;
            if (containsBodySpecificCosmZone(nonEmpty) && !isBareZoneName(zA.isEmpty() ? na : nb)) {
                return 0.0;
            }
        }

        // Normalize cosmetology synonyms (RF/РФ, УЗ/ультразвуковая, мануальная/ручная/механическая, etc.)
        String sa = normalizeCosmText(na);
        String sb = normalizeCosmText(nb);

        // If service name is a bare zone (e.g. "Лицо+шея" under category "BPL(фототерапия)"),
        // score via method + zone overlap instead of raw short-name string matching
        boolean methodMatched = !mA.isEmpty() && !mB.isEmpty() && mA.stream().anyMatch(mB::contains);
        if (methodMatched && !zA.isEmpty() && !zB.isEmpty()) {
            long zInter = zA.stream().filter(zB::contains).count();
            long zUnion = zA.size() + zB.size() - zInter;
            double zJacc = zUnion > 0 ? (double) zInter / zUnion : 0.0;
            // For fillers / biorevitalization, check that specific named brands don't conflict
            if (mA.contains("BIOREV") || mA.contains("FILLER")) {
                double base = generalSimilarity(sa, sb);
                return Math.min(1.0, 0.55 * base + 0.45 * zJacc);
            }
            double base = generalSimilarity(sa, sb);
            // Only boost bare-zone/apparatus matches when methods explicitly overlap AND zones align well
            if (zJacc >= 0.5) {
                return Math.min(1.0, Math.max(base, 0.50 * zJacc + 0.30 + 0.20 * base));
            }
            return base;
        }

        return generalSimilarity(sa, sb);
    }

    // =========================================================================
    // 3. BARBERSHOP (combo vs beard, head vs beard camo, father+son, synonyms)
    // =========================================================================
    private static double barberSimilarity(String rawA, String rawB, String na, String nb) {
        // 1. Father + son combo isolation
        boolean fsA = isFatherSon(na);
        boolean fsB = isFatherSon(nb);
        if (fsA != fsB) return 0.0;
        if (fsA) return 0.92;

        // 2. Kids haircut isolation
        boolean kidsA = isKids(na);
        boolean kidsB = isKids(nb);
        if (kidsA != kidsB) return 0.0;

        // 3. Combo (haircut + beard) vs single service (only haircut or only beard)
        boolean comboA = isBarberHairBeardCombo(rawA, na);
        boolean comboB = isBarberHairBeardCombo(rawB, nb);
        if (comboA != comboB) return 0.0;

        // 4. Camouflage / toning: head vs beard must NOT cross-match
        boolean camoA = isBarberCamo(na);
        boolean camoB = isBarberCamo(nb);
        if (camoA != camoB) return 0.0;
        if (camoA) {
            boolean headA = na.contains("голов");
            boolean beardA = na.contains("бород");
            boolean headB = nb.contains("голов");
            boolean beardB = nb.contains("бород");
            if ((headA && !beardA && beardB && !headB) || (beardA && !headA && headB && !beardB)) {
                return 0.0;
            }
        }

        // 5. Shave: head shave vs face/royal shave
        boolean shaveA = na.contains("брит");
        boolean shaveB = nb.contains("брит");
        if (shaveA && shaveB) {
            boolean shHeadA = na.contains("голов");
            boolean shHeadB = nb.contains("голов");
            if (shHeadA != shHeadB) return 0.0;
        }

        // 6. Beard-only vs haircut-only isolation
        boolean beardOnlyA = !comboA && !camoA && isBarberBeardOnly(na);
        boolean beardOnlyB = !comboB && !camoB && isBarberBeardOnly(nb);
        if (beardOnlyA != beardOnlyB) return 0.0;

        // 7. Buzz cut (под насадку / под машинку) vs regular scissor haircut
        boolean buzzA = !comboA && !beardOnlyA && isBarberBuzzCut(na);
        boolean buzzB = !comboB && !beardOnlyB && isBarberBuzzCut(nb);
        if (buzzA != buzzB) return 0.0;

        // 8. Normalize barbershop synonyms before scoring
        String sa = normalizeBarberText(na, comboA, beardOnlyA, buzzA, camoA);
        String sb = normalizeBarberText(nb, comboB, beardOnlyB, buzzB, camoB);
        return generalSimilarity(sa, sb);
    }

    // =========================================================================
    // 4. NAILS (action & area guards: manicure vs pedicure, repair/removal != extension)
    // =========================================================================
    private static double nailSimilarity(String rawA, String rawB, String na, String nb) {
        // Kids isolation
        if (isKids(na) != isKids(nb)) return 0.0;

        // Foot/pedicure vs hand/manicure conflict
        boolean footA = na.contains("педикюр") || na.contains("педекюр") || na.contains("стоп") || na.contains("пятк") || na.contains("для ног") || na.contains("ног ");
        boolean handA = na.contains("маникюр") || na.contains("для рук");
        boolean footB = nb.contains("педикюр") || nb.contains("педекюр") || nb.contains("стоп") || nb.contains("пятк") || nb.contains("для ног") || nb.contains("ног ");
        boolean handB = nb.contains("маникюр") || nb.contains("для рук");
        if ((footA && !handA && handB && !footB) || (handA && !footA && footB && !handB)) {
            return 0.0;
        }

        // Pure repair / removal must not match full extension or full manicure/pedicure
        boolean repairA = na.contains("ремонт") || na.contains("трещин");
        boolean repairB = nb.contains("ремонт") || nb.contains("трещин");
        if (repairA != repairB) return 0.0;

        boolean pureRemovalA = na.contains("снят") && !na.contains("маникюр") && !na.contains("педикюр") && !na.contains("покрыт") && !rawA.contains("+");
        boolean pureRemovalB = nb.contains("снят") && !nb.contains("маникюр") && !nb.contains("педикюр") && !nb.contains("покрыт") && !rawB.contains("+");
        if (pureRemovalA != pureRemovalB) return 0.0;

        // Standalone polish/coating must not match full manicure/pedicure + coating combo
        boolean purePolishA = na.contains("покрыт") && !na.contains("маникюр") && !na.contains("педикюр") && !na.contains("педекюр") && !rawA.contains("+");
        boolean purePolishB = nb.contains("покрыт") && !nb.contains("маникюр") && !nb.contains("педикюр") && !nb.contains("педекюр") && !rawB.contains("+");
        if (purePolishA != purePolishB) return 0.0;

        // "без покрытия" must not match "с покрытием" / "гель-лак"
        boolean noCoatA = na.contains("без покрыт");
        boolean withCoatA = na.contains("с покрыт") || na.contains("гель лак") || na.contains("шеллак");
        boolean noCoatB = nb.contains("без покрыт");
        boolean withCoatB = nb.contains("с покрыт") || nb.contains("гель лак") || nb.contains("шеллак");
        if ((noCoatA && withCoatB) || (noCoatB && withCoatA)) return 0.0;

        // Smart foot treatment vs toes-only treatment
        boolean soleA = na.contains("стоп") && !na.contains("пальц");
        boolean toesA = na.contains("пальц") && !na.contains("стоп");
        boolean soleB = nb.contains("стоп") && !nb.contains("пальц");
        boolean toesB = nb.contains("пальц") && !nb.contains("стоп");
        if ((soleA && toesB) || (toesA && soleB)) return 0.0;

        return generalSimilarity(na, nb);
    }

    // =========================================================================
    // 5. BROWS / LASHES (lamination == long-term styling, lower != upper, lami != extension)
    // =========================================================================
    private static double browLashSimilarity(String rawA, String rawB, String na, String nb) {
        // Lower lashes must NOT match upper/regular lashes
        boolean lowerA = na.contains("нижн");
        boolean lowerB = nb.contains("нижн");
        if (lowerA != lowerB) return 0.0;

        // Lamination vs extension vs removal must NOT cross-match
        boolean extA = na.contains("наращ");
        boolean extB = nb.contains("наращ");
        boolean remA = na.contains("снят");
        boolean remB = nb.contains("снят");
        boolean lamiA = na.contains("ламин") || na.contains("долговремен") || na.contains("укладк");
        boolean lamiB = nb.contains("ламин") || nb.contains("долговремен") || nb.contains("укладк");

        if (remA != remB) return 0.0;
        if (extA != extB) return 0.0;
        if (lamiA != lamiB) return 0.0;

        // Lash extension: correction != full extension, and distinct volumes (classic vs 2D vs 3D vs 4D/5D) must not mix
        if (extA) {
            boolean corrA = na.contains("коррекц");
            boolean corrB = nb.contains("коррекц");
            if (corrA != corrB) return 0.0;
            String vA = extractLashVolume(na);
            String vB = extractLashVolume(nb);
            if (vA != null && vB != null && !vA.equals(vB)) return 0.0;
        }

        String sa = na.replaceAll("долговременн[а-я]*\\s+укладк[а-я]*", "ламинирование");
        String sb = nb.replaceAll("долговременн[а-я]*\\s+укладк[а-я]*", "ламинирование");
        return generalSimilarity(sa, sb);
    }

    private static String extractLashVolume(String norm) {
        String p = " " + norm + " ";
        if (p.contains(" классик") || p.contains(" 1d ") || p.contains(" 1д ")) return "1D";
        if (p.contains(" 1 5d") || p.contains(" 1 5д") || p.contains(" полутор")) return "1.5D";
        if (p.contains(" 2d ") || p.contains(" 2д ") || p.contains(" двойн")) return "2D";
        if (p.contains(" 3d ") || p.contains(" 3д ") || p.contains(" тройн")) return "3D";
        if (p.contains(" 4d ") || p.contains(" 4д ") || p.contains(" 5d ") || p.contains(" 5д ") || p.contains(" голливуд") || p.contains(" мега")) return "4D+";
        return null;
    }

    // =========================================================================
    // 5b. HAIR (prevent different coloring techniques matching via "-ование" suffix)
    // =========================================================================
    private static double hairSimilarity(String na, String nb) {
        String tA = extractHairTechnique(na);
        String tB = extractHairTechnique(nb);
        if (tA != null && tB != null && !tA.equals(tB)) {
            return 0.0;
        }
        return generalSimilarity(na, nb);
    }

    private static String extractHairTechnique(String norm) {
        if (norm.contains("мелиров")) return "HIGHLIGHT";
        if (norm.contains("тониров") || norm.contains("камуфляж")) return "TONING";
        if (norm.contains("airtouch") || norm.contains("эйртач") || norm.contains("аиртач")) return "AIRTOUCH";
        if (norm.contains("шатуш") || norm.contains("балаяж") || norm.contains("омбре")) return "BALAYAGE";
        if (norm.contains("тотал блонд") || norm.contains("обесцвеч") || norm.contains("осветлен")) return "BLOND";
        if (norm.contains("ботокс") || norm.contains("кератин") || norm.contains("нанопласт")) return "RECONSTRUCT";
        if (norm.contains("челк") || norm.contains("чёлка")) return "BANGS";
        return null;
    }

    // =========================================================================
    // Helpers: cluster, format, gender, synonyms, zones
    // =========================================================================
    private static String effectiveCluster(Candidate c) {
        if (c.clusterCode() != null && !c.clusterCode().isBlank() && !"OTHER".equalsIgnoreCase(c.clusterCode())) {
            return c.clusterCode().toUpperCase(Locale.ROOT);
        }
        String derived = deriveCluster(c.canonicalCode());
        if (derived != null) return derived;
        if (hasEpilKeywords(c.name(), c.category())) return "EPIL";
        return null;
    }

    private static boolean hasEpilKeywords(String name, String category) {
        String joined = (normalizeText(name) + " " + normalizeText(category)).trim();
        if (joined.isEmpty()) return false;
        // "коррекция воском" in barbershops is barber wax, not body epilation
        if (joined.contains("барбер") || joined.contains("бород") || joined.contains("бров")) return false;
        return joined.contains("эпиляц") || joined.contains("депиляц") || joined.contains("шугаринг")
                || joined.contains("фитосмол") || joined.contains("ваксинг") || joined.contains("диодн")
                || joined.contains("александрит");
    }

    private static boolean isHolidaySurcharge(String raw) {
        if (raw == null) return false;
        String low = raw.toLowerCase(Locale.ROOT);
        return low.contains("приоритетное бронирование") || low.contains("31.12") || low.contains("ночной тариф");
    }

    private static boolean isPerUnit(String raw) {
        if (raw == null) return false;
        String low = raw.toLowerCase(Locale.ROOT).replace('ё', 'е');
        return low.contains("1 ед") || low.contains("за ед") || low.contains("за 1 ед")
                || low.contains("единиц") || low.contains("за всп") || low.contains("1 всп")
                || low.contains("вспышк") || low.contains("1 шт") || low.contains("за шт")
                || low.contains("за очаг") || low.contains("1 элемент") || low.contains("1 лини");
    }

    private static boolean isSubscription(String raw) {
        if (raw == null) return false;
        String low = raw.toLowerCase(Locale.ROOT).replace('ё', 'е');
        return low.contains("абонемент") || low.contains("курс ")
                || low.matches(".*\\b([3-9]|10)\\s*(процедур|сеанс|посещ).*");
    }

    private static String extractGender(String name, String category) {
        String lowName = " " + normalizeText(name) + " ";
        String lowCat = " " + normalizeText(category) + " ";
        boolean mName = hasMaleMarker(lowName);
        boolean fName = hasFemaleMarker(lowName);
        if (mName && !fName) return "M";
        if (fName && !mName) return "F";
        boolean mCat = hasMaleMarker(lowCat);
        boolean fCat = hasFemaleMarker(lowCat);
        if (mCat && !fCat) return "M";
        if (fCat && !mCat) return "F";
        return null;
    }

    private static boolean hasMaleMarker(String padded) {
        return padded.contains(" муж ") || padded.contains(" мужск") || padded.contains(" мужчин") || padded.contains(" для мужчин");
    }

    private static boolean hasFemaleMarker(String padded) {
        return padded.contains(" жен ") || padded.contains(" женск") || padded.contains(" женщин") || padded.contains(" для женщин");
    }

    private static boolean isKids(String norm) {
        return norm.contains("детск") || norm.contains("ребен") || norm.contains("до 10") || norm.contains("до 12") || norm.contains("6 12");
    }

    private static boolean isFatherSon(String norm) {
        return (norm.contains("пап") || norm.contains("отец") || norm.contains("отц")) && norm.contains("сын");
    }

    private static boolean isBarberHairBeardCombo(String raw, String norm) {
        boolean hasBeard = norm.contains("бород");
        if (!hasBeard) return false;
        boolean hasHeadCut = norm.contains("стрижк") || norm.contains("насадк") || norm.contains("машинк");
        if (!hasHeadCut) return false;
        // Explicit combo markers ('+', 'комплекс', 'комбо') checked FIRST so "Стрижка + борода"
        // is never mistaken for "стрижка бороды" after '+' is stripped during normalization!
        boolean hasExplicitPlus = raw != null && raw.contains("+")
                && !raw.toLowerCase(Locale.ROOT).matches(".*(бород[а-я]*\\s*\\+\\s*ус|ус[а-я]*\\s*\\+\\s*бород).*");
        if (hasExplicitPlus || norm.contains("комплекс") || norm.contains("комбо")) {
            return true;
        }
        // "стрижка бороды" / "стрижка усов и бороды" / "стрижка бороды/усов триммером" is beard-only
        if (norm.contains("стрижка бород") || norm.contains("стрижка усов и бород")) {
            return false;
        }
        if (norm.startsWith("борода под") || norm.contains("бороды под") || norm.contains("борода триммер")) {
            return false;
        }
        return norm.contains("стрижка и ");
    }

    private static boolean isBarberCamo(String norm) {
        return norm.contains("камуфляж") || norm.contains("тониров");
    }

    private static boolean isBarberBeardOnly(String norm) {
        return norm.contains("бород") || norm.contains("усов") || norm.contains("усы");
    }

    private static boolean isBarberBuzzCut(String norm) {
        return norm.contains("насадк") || norm.contains("машинк") || norm.contains("под 0") || norm.contains("под ноль") || norm.contains("шейвер");
    }

    private static String normalizeBarberText(String norm, boolean combo, boolean beardOnly, boolean buzz, boolean camo) {
        String s = norm;
        if (camo) {
            s = s.replaceAll("тонирован[а-я]*|тонировк[а-я]*", "камуфляж");
        }
        if (beardOnly || combo) {
            s = s.replaceAll("архитектур[а-я]*|оформлен[а-я]*|коррекц[а-я]*", "моделирование");
            s = s.replaceAll("придание формы и окантовка[а-я ]*", "");
        }
        if (buzz) {
            s = s.replaceAll("под одну насадку|под насадку|одна насадка|1 2 насадки|под машинку|машинкой|под 0|под ноль", "стрижка под насадку");
            if (!s.contains("стрижк")) s = "стрижка " + s;
        }
        if (combo) {
            s = s.replace("комплекс", "").replace("комбо", "").trim();
            if (!s.contains("моделирование")) {
                s = s.replace("бород", "моделирование бород");
            }
        }
        // "стрижка" in barbershop == "мужская стрижка" == "модельная стрижка"
        s = s.replace("модельная стрижка", "мужская стрижка");
        if (s.equals("стрижка")) s = "мужская стрижка";
        return s.replaceAll("\\s+", " ").trim();
    }

    private static Set<String> extractCosmMethods(String rawName, String category) {
        // First extract methods strictly from the service name itself so broad categories like
        // "Чистки, пилинги" don't bleed PEELING into a pure "Чистка спины" service.
        String normName = normalizeText(rawName);
        Set<String> out = extractCosmMethodsFromText(normName);
        if (out.isEmpty() && category != null && !category.isBlank()) {
            out = extractCosmMethodsFromText(normalizeText(category));
        }
        return out;
    }

    private static Set<String> extractCosmMethodsFromText(String norm) {
        Set<String> out = new HashSet<>();
        if (norm.isEmpty()) return out;
        for (var e : COSM_METHODS.entrySet()) {
            for (String kw : e.getValue()) {
                if (containsKeyword(norm, kw)) {
                    out.add(e.getKey());
                    break;
                }
            }
        }
        // Disambiguate overlapping keywords:
        // 1) "Микроигольчатый пилинг" is PEELING, not RF-lifting (unless RF/РФ is also mentioned)
        if (out.contains("PEELING") && out.contains("RF") && !containsKeyword(norm, "rf") && !containsKeyword(norm, "рф")) {
            out.remove("RF");
        }
        // 2) "Фракционный RF" is RF, not laser resurfacing (unless laser/co2/fotona/шлифовк is mentioned)
        if (out.contains("RF") && out.contains("LASER_RESURF")
                && !norm.contains("лазер") && !norm.contains("шлифовк") && !norm.contains("fotona") && !norm.contains("co2") && !norm.contains("со2")) {
            out.remove("LASER_RESURF");
        }
        return out;
    }

    private static Set<String> extractCosmZones(String norm) {
        Set<String> out = new HashSet<>();
        for (var e : COSM_ZONES.entrySet()) {
            for (String kw : e.getValue()) {
                if (containsKeyword(norm, kw)) {
                    out.add(e.getKey());
                    break;
                }
            }
        }
        return out;
    }

    private static boolean containsBodySpecificCosmZone(Set<String> zones) {
        for (String z : zones) {
            if (z.equals("LEGS") || z.equals("ARMS") || z.equals("BELLY") || z.equals("GLUTES")
                    || z.equals("BACK") || z.equals("FLANKS") || z.equals("BODY") || z.equals("INTIMATE")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBareZoneName(String norm) {
        Set<String> z = extractCosmZones(norm);
        if (z.isEmpty()) return false;
        int toks = meaningfulTokens(norm).size();
        return toks <= 3;
    }

    private static String normalizeCosmText(String norm) {
        return norm
                .replaceAll("\\bрф\\b", "rf")
                .replaceAll("\\bсмас\\b", "smas")
                .replaceAll("\\bуз\\b", "ультразвуковая")
                .replaceAll("мануальн[а-я]*|ручн[а-я]*", "механическая")
                .replaceAll("многоигольчат[а-я]*|игольчат[а-я]*", "микроигольчатый")
                .replaceAll("коллагеностимуляц[а-я]*", "коллагенотерапия")
                .replaceAll("\\s+", " ").trim();
    }

    private static Set<String> extractEpilZones(String norm) {
        Set<String> found = new HashSet<>();
        for (var entry : EPIL_ZONE_TAGS.entrySet()) {
            for (String kw : entry.getValue()) {
                if (containsKeyword(norm, kw)) {
                    found.add(entry.getKey());
                    break;
                }
            }
        }
        // "неглубокое бикини" is NOT deep bikini
        if (norm.contains("неглубок")) {
            found.remove("BIKINI_DEEP");
            found.add("BIKINI_CLASSIC");
        }
        // If BELLY_LINE matched ("дорожка на животе"), remove generic BELLY so it doesn't falsely match "живот полностью"
        if (found.contains("BELLY_LINE")) {
            found.remove("BELLY");
        }
        return found;
    }

    private static boolean containsKeyword(String norm, String kw) {
        if (kw.contains(" ")) {
            String[] parts = kw.split(" ");
            for (String p : parts) {
                if (!containsSingleTokenOrSubstr(norm, p)) return false;
            }
            return true;
        }
        return containsSingleTokenOrSubstr(norm, kw);
    }

    private static boolean containsSingleTokenOrSubstr(String norm, String kw) {
        // Short keywords like "бак", "нос", "уш", "rf", "рф", "лоб", "губ" must match at token start
        if (kw.length() <= 4) {
            for (String tok : norm.split(" ")) {
                if (tok.startsWith(kw)) return true;
            }
            return false;
        }
        return norm.contains(kw);
    }

    private static boolean isComplex(String raw, String norm) {
        return (raw != null && raw.contains("+")) || norm.contains("комплекс") || norm.contains("сет");
    }

    private static int extractComplexTier(String raw, String norm) {
        if (!isComplex(raw, norm)) return 0;
        String padded = " " + norm + " ";
        if (padded.contains(" s ") || padded.contains(" мини") || padded.contains(" 1 ") || norm.endsWith(" 1") || norm.endsWith(" s")) return 1;
        if (padded.contains(" m ") || padded.contains(" стандарт") || padded.contains(" 2 ") || norm.endsWith(" 2") || norm.endsWith(" m")) return 2;
        if (padded.contains(" l ") || padded.contains(" xl ") || padded.contains(" макси") || padded.contains(" 3 ") || norm.endsWith(" 3") || norm.endsWith(" l")) return 3;
        return 0;
    }

    private static double generalSimilarity(String na, String nb) {
        double tok = tokenDice(na, nb);
        double bg = charBigramDice(stripStopWords(na), stripStopWords(nb));
        return 0.65 * tok + 0.35 * bg;
    }

    private static String normalizeText(String raw) {
        if (raw == null) return "";
        String s = raw.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replace("логт", "локт")
                .replace("бикинии", "бикини");
        s = NON_WORD.matcher(s).replaceAll(" ").trim();
        return s.replaceAll("\\s+", " ");
    }

    private static String stripStopWords(String norm) {
        StringBuilder sb = new StringBuilder();
        for (String tok : norm.split(" ")) {
            if (tok.length() < 2) continue;
            if (STOP_WORDS.contains(tok)) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(tok);
        }
        return sb.toString();
    }

    private static double tokenDice(String na, String nb) {
        List<String> ta = meaningfulTokens(na);
        List<String> tb = meaningfulTokens(nb);
        if (ta.isEmpty() || tb.isEmpty()) return 0.0;
        int matches = 0;
        boolean[] used = new boolean[tb.size()];
        for (String a : ta) {
            int bestIdx = -1;
            double bestSim = 0.0;
            for (int j = 0; j < tb.size(); j++) {
                if (used[j]) continue;
                double sim = tokenSim(a, tb.get(j));
                if (sim >= 0.72 && sim > bestSim) {
                    bestSim = sim;
                    bestIdx = j;
                }
            }
            if (bestIdx >= 0) {
                used[bestIdx] = true;
                matches++;
            }
        }
        return (2.0 * matches) / (ta.size() + tb.size());
    }

    private static List<String> meaningfulTokens(String norm) {
        List<String> out = new ArrayList<>();
        for (String tok : norm.split(" ")) {
            if (tok.length() < 2) continue;
            if (STOP_WORDS.contains(tok)) continue;
            out.add(tok);
        }
        return out;
    }

    private static double tokenSim(String a, String b) {
        if (a.equals(b)) return 1.0;
        int minLen = Math.min(a.length(), b.length());
        if (minLen >= 4) {
            int pref = 0;
            while (pref < minLen && a.charAt(pref) == b.charAt(pref)) pref++;
            if (pref >= 4 && (double) pref / Math.max(a.length(), b.length()) >= 0.6) {
                return 0.92;
            }
        }
        return charBigramDice(a, b);
    }

    private static double charBigramDice(String a, String b) {
        if (a.length() < 2 || b.length() < 2) return a.equals(b) ? 1.0 : 0.0;
        Set<String> ba = new HashSet<>();
        for (int i = 0; i < a.length() - 1; i++) ba.add(a.substring(i, i + 2));
        Set<String> bb = new HashSet<>();
        for (int i = 0; i < b.length() - 1; i++) bb.add(b.substring(i, i + 2));
        int inter = 0;
        for (String x : ba) if (bb.contains(x)) inter++;
        return (2.0 * inter) / (ba.size() + bb.size());
    }
}
