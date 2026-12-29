package ru.pixie.cabinet.service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Pure name/zone-based service matcher used on top of coarse {@code canonical_code} groups.
 * Guarantees that unrelated services within the same broad taxonomy bucket (e.g. "усики" vs "ареолы")
 * are NEVER paired together — if no genuine match exists, returns empty ("нет пары").
 */
public final class ServiceNameMatcher {

    public record Candidate(long id, String name, String category, String canonicalCode, Double price) {}

    private static final double MIN_MATCH_SCORE = 0.45;

    private static final Pattern NON_WORD = Pattern.compile("[^a-zа-я0-9/]+");
    private static final Set<String> STOP_WORDS = Set.of(
            "воск", "шугаринг", "сахар", "лазер", "лазерн", "эпиляция", "депиляция", "ваксинг",
            "нитью", "нить", "зона", "зоны", "женск", "мужск", "услуга", "процедура",
            "мастер", "топ", "категория", "акция", "по", "на", "и", "в", "с", "для", "от", "до"
    );

    /**
     * Distinct anatomical/service zones: if both services specify zones and have zero overlap,
     * they must NEVER be matched together.
     */
    private static final Map<String, List<String>> ZONE_TAGS = new LinkedHashMap<>();
    static {
        ZONE_TAGS.put("USIKI", List.of("усик", "верхн губа", "верхняя губа", "над губой", "губа"));
        ZONE_TAGS.put("BAKI", List.of("бакенбард", "баки"));
        ZONE_TAGS.put("CHIN", List.of("подбородок", "подбородк"));
        ZONE_TAGS.put("CHEEKS", List.of("щек", "щёк"));
        ZONE_TAGS.put("NOSE_EARS", List.of("нос", "уш", "ушей", "полость носа"));
        ZONE_TAGS.put("FACE_FULL", List.of("лицо полн", "лицо целиком", "все лицо", "всё лицо"));
        ZONE_TAGS.put("AREOLA", List.of("ареол", "ореол", "соск"));
        ZONE_TAGS.put("BELLY_LINE", List.of("дорожк", "белая линия", "белой линии"));
        ZONE_TAGS.put("BELLY", List.of("живот"));
        ZONE_TAGS.put("BACK_LOWER", List.of("поясниц", "крестц"));
        ZONE_TAGS.put("BACK", List.of("спин"));
        ZONE_TAGS.put("GLUTES", List.of("ягодиц", "попа", "межъягодич"));
        ZONE_TAGS.put("ARMS_HALF", List.of("до локт", "до логт", "рук 1/2", "руки 1/2", "половин рук", "предплеч", "выше локт"));
        ZONE_TAGS.put("ARMS_FULL", List.of("рук полн", "руки полн", "руки целиком"));
        ZONE_TAGS.put("LEGS_HALF", List.of("голен", "бедр", "бёдр", "ног 1/2", "ноги 1/2", "до колен"));
        ZONE_TAGS.put("LEGS_FULL", List.of("ног полн", "ноги полн", "ноги целиком"));
        ZONE_TAGS.put("BIKINI_DEEP", List.of("глубок бикин", "бикини глубок", "тотальн бикин", "бикини тотальн", "бразильск"));
        ZONE_TAGS.put("BIKINI_CLASSIC", List.of("классич бикин", "бикини классич", "классик бикин", "бикини классик", "по линии бель", "по нижнему бель"));
        ZONE_TAGS.put("ARMPITS", List.of("подмыш"));
        ZONE_TAGS.put("NECK", List.of("шея", "шеи"));
        ZONE_TAGS.put("CHEST", List.of("груд", "декольте"));
        ZONE_TAGS.put("FINGERS", List.of("пальц", "кисти", "стоп"));
    }

    private ServiceNameMatcher() {}

    public static Optional<Candidate> findBestMatch(Candidate own, List<Candidate> candidates) {
        if (own == null || candidates == null || candidates.isEmpty()) return Optional.empty();
        double ownPrice = own.price() == null ? 0.0 : own.price();

        Candidate best = null;
        double bestScore = 0.0;
        double bestPriceDiff = Double.MAX_VALUE;

        for (Candidate c : candidates) {
            if (c == null || c.name() == null || c.name().isBlank()) continue;
            double sc = similarity(own, c);
            if (sc < MIN_MATCH_SCORE) continue;

            double pDiff = (ownPrice > 0 && c.price() != null && c.price() > 0)
                    ? Math.abs(c.price() - ownPrice) / Math.max(ownPrice, c.price())
                    : 1.0;

            if (best == null || sc > bestScore + 0.06 || (Math.abs(sc - bestScore) <= 0.06 && pDiff < bestPriceDiff)) {
                best = c;
                bestScore = sc;
                bestPriceDiff = pDiff;
            }
        }
        return Optional.ofNullable(best);
    }

    public static double similarity(Candidate a, Candidate b) {
        String na = normalizeText(a.name());
        String nb = normalizeText(b.name());
        if (na.isEmpty() || nb.isEmpty()) return 0.0;
        if (na.equals(nb)) return 1.0;

        // 1. Zone consistency check (hard reject conflicting zones!)
        Set<String> za = extractZones(na);
        Set<String> zb = extractZones(nb);
        if (!za.isEmpty() && !zb.isEmpty()) {
            boolean anyOverlap = za.stream().anyMatch(zb::contains);
            if (!anyOverlap) {
                return 0.0; // e.g. USIKI vs AREOLA, ARMS_HALF vs GLUTES, BIKINI_DEEP vs BIKINI_CLASSIC
            }
        } else if (za.isEmpty() != zb.isEmpty()) {
            // One specifies an explicit anatomical zone while the other does not — strong penalty unless complex
            if (!isComplex(na) && !isComplex(nb)) {
                return 0.0;
            }
        }

        // 2. Complex tier consistency (S/mini/1 vs M/standard/2 vs L/maxi/3)
        int tierA = extractComplexTier(na);
        int tierB = extractComplexTier(nb);
        if (tierA > 0 && tierB > 0) {
            if (tierA == tierB) return 0.90;
            return 0.15; // S != L
        }

        // 3. Full vs half/partial conflict check
        boolean fullA = na.contains("полн") || na.contains("целиком");
        boolean halfA = na.contains("1/2") || na.contains("до локт") || na.contains("до логт") || na.contains("до колен") || na.contains("голен") || na.contains("бедр");
        boolean fullB = nb.contains("полн") || nb.contains("целиком");
        boolean halfB = nb.contains("1/2") || nb.contains("до локт") || nb.contains("до логт") || nb.contains("до колен") || nb.contains("голен") || nb.contains("бедр");
        if ((fullA && halfB && !fullB) || (fullB && halfA && !fullA)) {
            return 0.0;
        }

        // 4. If zones matched cleanly (e.g. USIKI == USIKI, ARMPITS == ARMPITS, ARMS_HALF == ARMS_HALF)
        if (!za.isEmpty() && !zb.isEmpty()) {
            long inter = za.stream().filter(zb::contains).count();
            long union = za.size() + zb.size() - inter;
            double zoneJaccard = union > 0 ? (double) inter / union : 0.0;
            double tokenSim = tokenDice(na, nb);
            return Math.min(1.0, 0.55 * zoneJaccard + 0.45 * Math.max(zoneJaccard, tokenSim));
        }

        // 5. General beauty services (nails, hair, brows, massage, barber, cosmetology)
        double tok = tokenDice(na, nb);
        double bg = charBigramDice(stripStopWords(na), stripStopWords(nb));
        return 0.65 * tok + 0.35 * bg;
    }

    private static Set<String> extractZones(String norm) {
        Set<String> found = new HashSet<>();
        for (var entry : ZONE_TAGS.entrySet()) {
            for (String kw : entry.getValue()) {
                if (containsKeyword(norm, kw)) {
                    found.add(entry.getKey());
                    break;
                }
            }
        }
        // If BELLY_LINE matched ("дорожка на животе"), remove generic BELLY so it doesn't falsely match "живот полностью"
        if (found.contains("BELLY_LINE")) {
            found.remove("BELLY");
        }
        // If BIKINI_DEEP or BIKINI_CLASSIC matched, keep them distinct
        return found;
    }

    private static boolean containsKeyword(String norm, String kw) {
        if (kw.contains(" ")) {
            String[] parts = kw.split(" ");
            for (String p : parts) {
                if (!norm.contains(p)) return false;
            }
            return true;
        }
        // Short keywords like "бак", "нос", "уш" must match at token start to avoid false substring hits
        if (kw.length() <= 4) {
            for (String tok : norm.split(" ")) {
                if (tok.startsWith(kw)) return true;
            }
            return false;
        }
        return norm.contains(kw);
    }

    private static boolean isComplex(String norm) {
        return norm.contains("комплекс") || norm.contains("сет") || norm.contains("+");
    }

    private static int extractComplexTier(String norm) {
        if (!isComplex(norm)) return 0;
        String padded = " " + norm + " ";
        if (padded.contains(" s ") || padded.contains(" мини") || padded.contains(" 1 ") || norm.endsWith(" 1") || norm.endsWith(" s")) return 1;
        if (padded.contains(" m ") || padded.contains(" стандарт") || padded.contains(" 2 ") || norm.endsWith(" 2") || norm.endsWith(" m")) return 2;
        if (padded.contains(" l ") || padded.contains(" xl ") || padded.contains(" макси") || padded.contains(" 3 ") || norm.endsWith(" 3") || norm.endsWith(" l")) return 3;
        return 0;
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
