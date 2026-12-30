package ru.pixie.cabinet.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.pixie.cabinet.model.TariffCatalog;
import ru.pixie.cabinet.security.CabinetPrincipal;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class WorkspaceProvisionService {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceProvisionService.class);
    public static final long DEFAULT_SHOWCASE_COMPANY_ID = 302904L; // Malina_epill (Краснодар)
    private static final List<Long> SHOWCASE_IDS = List.of(302904L, 296454L, 309148L, 236838L, 198091L);

    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();
    private volatile Boolean ownServiceIdSupported;

    public WorkspaceProvisionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private boolean supportsOwnServiceId() {
        Boolean cached = this.ownServiceIdSupported;
        if (Boolean.TRUE.equals(cached)) return true;
        try {
            Integer cnt = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.columns
                    WHERE table_schema = 'saas' AND table_name = 'tracked_services' AND column_name = 'own_service_id'
                    """, Integer.class);
            boolean ok = cnt != null && cnt > 0;
            if (ok) this.ownServiceIdSupported = true;
            return ok;
        } catch (Exception ex) {
            return false;
        }
    }

    public List<Map<String, Object>> listShowcaseSalons() {
        String in = String.join(",", Collections.nCopies(SHOWCASE_IDS.size(), "?"));
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT c.id, c.name, c.city, c.address, c.platform_code,
                       c.yandex_rating, c.two_gis_rating,
                       (SELECT COUNT(*) FROM collect.salon_competitor_edges l WHERE l.source_company_id = c.id) AS comp_cnt
                FROM app.platform_companies c
                WHERE c.id IN (""" + in + """
                ) AND c.is_active = TRUE
                ORDER BY CASE c.id
                    WHEN 302904 THEN 1
                    WHEN 296454 THEN 2
                    WHEN 309148 THEN 3
                    WHEN 236838 THEN 4
                    WHEN 198091 THEN 5
                    ELSE 9
                END
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("companyId", rs.getLong("id"));
            m.put("name", rs.getString("name"));
            m.put("city", rs.getString("city"));
            m.put("address", rs.getString("address"));
            m.put("platform", rs.getString("platform_code"));
            m.put("yandexRating", rs.getObject("yandex_rating"));
            m.put("twoGisRating", rs.getObject("two_gis_rating"));
            m.put("competitorsCount", rs.getInt("comp_cnt"));
            return m;
        }, SHOWCASE_IDS.toArray());
        if (!rows.isEmpty()) return rows;
        // Fallback: any active beauty salon with competitor edges
        return jdbc.query("""
                SELECT c.id, c.name, c.city, c.address, c.platform_code,
                       c.yandex_rating, c.two_gis_rating,
                       COUNT(l.target_company_id) AS comp_cnt
                FROM app.platform_companies c
                JOIN collect.salon_competitor_edges l ON l.source_company_id = c.id
                WHERE c.is_active = TRUE
                GROUP BY c.id
                ORDER BY comp_cnt DESC
                LIMIT 5
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("companyId", rs.getLong("id"));
            m.put("name", rs.getString("name"));
            m.put("city", rs.getString("city"));
            m.put("address", rs.getString("address"));
            m.put("platform", rs.getString("platform_code"));
            m.put("yandexRating", rs.getObject("yandex_rating"));
            m.put("twoGisRating", rs.getObject("two_gis_rating"));
            m.put("competitorsCount", rs.getInt("comp_cnt"));
            return m;
        });
    }

    @Transactional
    public CabinetPrincipal provisionOrGetForCompany(
            long companyId,
            String displayName,
            Long telegramChatId,
            String telegramUsername
    ) {
        Map<String, Object> salon = loadCompanyBasic(companyId);
        if (salon == null) {
            throw new IllegalArgumentException("Салон #" + companyId + " не найден в базе Пикси");
        }
        String salonName = String.valueOf(salon.get("name"));
        String city = salon.get("city") == null ? "краснодар" : String.valueOf(salon.get("city"));

        // 1. Find or create user in saas.users
        String username = (telegramChatId != null)
                ? "tg_" + telegramChatId
                : "salon_" + companyId;
        String safeTg = (telegramUsername != null && !telegramUsername.isBlank())
                ? telegramUsername.replaceFirst("^@", "")
                : "owner_" + companyId;
        String safeName = (displayName != null && !displayName.isBlank()) ? displayName : salonName;

        Long userId = telegramChatId != null
                ? jdbc.query("SELECT id FROM saas.users WHERE username = ? OR telegram_chat_id = ? LIMIT 1",
                        rs -> rs.next() ? rs.getLong("id") : null, username, telegramChatId)
                : jdbc.query("SELECT id FROM saas.users WHERE username = ? LIMIT 1",
                        rs -> rs.next() ? rs.getLong("id") : null, username);
        if (userId == null) {
            userId = jdbc.queryForObject("""
                    INSERT INTO saas.users (username, full_name, password_hash, role, is_active, telegram_chat_id, telegram_username, last_login_at)
                    VALUES (?, ?, 'TELEGRAM_AUTH', 'CLIENT', true, ?, ?, clock_timestamp())
                    RETURNING id
                    """, Long.class, username, safeName, telegramChatId, safeTg);
        } else {
            jdbc.update("""
                    UPDATE saas.users
                    SET last_login_at = clock_timestamp(),
                        telegram_chat_id = COALESCE(?, telegram_chat_id),
                        telegram_username = COALESCE(NULLIF(?, ''), telegram_username),
                        updated_at = clock_timestamp()
                    WHERE id = ?
                    """, telegramChatId, telegramUsername, userId);
        }

        // 2. Find or create workspace in saas.workspaces linked to company_id
        Long workspaceId = jdbc.query(
                "SELECT id FROM saas.workspaces WHERE company_id = ? ORDER BY id ASC LIMIT 1",
                rs -> rs.next() ? rs.getLong("id") : null,
                companyId
        );
        if (workspaceId == null) {
            TariffCatalog.TariffPlan defaultPlan = TariffCatalog.resolve("rhythm");
            Timestamp paidUntil = Timestamp.from(Instant.now().plus(30, ChronoUnit.DAYS));
            workspaceId = jdbc.queryForObject("""
                    INSERT INTO saas.workspaces (
                        owner_user_id, name, tariff_code, city, status,
                        company_id, extra_competitors_slots, extra_recipients_slots,
                        onboarding_completed, first_report_sent, paid_until, auto_renew
                    )
                    VALUES (?, ?, ?, ?, 'ACTIVE', ?, 0, 0, true, false, ?, true)
                    RETURNING id
                    """, Long.class, userId, salonName, defaultPlan.code(), city, companyId, paidUntil);
            seedDefaultWorkspaceData(workspaceId, companyId, defaultPlan.competitorsLimit(), defaultPlan.servicesLimit(), safeTg);
            log.info("Auto-provisioned real Pixie workspace #{} for company #{} ({})", workspaceId, companyId, salonName);
        } else {
            ensureMinimumDefaults(workspaceId, companyId, safeTg);
        }

        return new CabinetPrincipal(userId, workspaceId, companyId, safeName, safeTg);
    }

    @Transactional
    public CabinetPrincipal loginByTelegramUser(long telegramUserId, String firstName, String lastName, String username, Long preferredCompanyId) {
        String fullName = ((firstName == null ? "" : firstName) + " " + (lastName == null ? "" : lastName)).trim();
        if (fullName.isEmpty()) fullName = username != null ? "@" + username : "Владелец салона";

        Long existingCompanyId = jdbc.query("""
                SELECT w.company_id
                FROM saas.workspaces w
                JOIN saas.users u ON u.id = w.owner_user_id
                WHERE u.telegram_chat_id = ? AND w.company_id IS NOT NULL
                ORDER BY w.id ASC LIMIT 1
                """, rs -> rs.next() ? rs.getLong("company_id") : null, telegramUserId);

        long cid = preferredCompanyId != null && preferredCompanyId > 0
                ? preferredCompanyId
                : (existingCompanyId != null ? existingCompanyId : DEFAULT_SHOWCASE_COMPANY_ID);

        return provisionOrGetForCompany(cid, fullName, telegramUserId, username);
    }

    @Transactional
    public Optional<CabinetPrincipal> consumeMagicLink(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT m.user_id, m.workspace_id, w.company_id,
                       COALESCE(u.full_name, w.name) AS display_name,
                       COALESCE(u.telegram_username, '') AS tg_user
                FROM saas.magic_links m
                JOIN saas.workspaces w ON w.id = m.workspace_id
                LEFT JOIN saas.users u ON u.id = m.user_id
                WHERE m.token = ?
                  AND m.used_at IS NULL
                  AND m.expires_at > clock_timestamp()
                """, (rs, i) -> Map.of(
                "userId", rs.getLong("user_id"),
                "workspaceId", rs.getLong("workspace_id"),
                "companyId", rs.getLong("company_id"),
                "displayName", rs.getString("display_name"),
                "tgUser", rs.getString("tg_user")
        ), token.trim());
        if (rows.isEmpty()) return Optional.empty();

        jdbc.update("UPDATE saas.magic_links SET used_at = clock_timestamp() WHERE token = ?", token.trim());
        Map<String, Object> r = rows.get(0);
        return Optional.of(new CabinetPrincipal(
                ((Number) r.get("userId")).longValue(),
                ((Number) r.get("workspaceId")).longValue(),
                ((Number) r.get("companyId")).longValue(),
                String.valueOf(r.get("displayName")),
                String.valueOf(r.get("tgUser"))
        ));
    }

    public String createMagicLinkToken(long userId, long workspaceId) {
        byte[] buf = new byte[24];
        random.nextBytes(buf);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
        Timestamp expires = Timestamp.from(Instant.now().plus(15, ChronoUnit.MINUTES));
        jdbc.update("""
                INSERT INTO saas.magic_links (token, user_id, workspace_id, expires_at)
                VALUES (?, ?, ?, ?)
                """, token, userId, workspaceId, expires);
        return token;
    }

    public Map<String, Object> requestTelegramLoginCode(String userRef, Long companyId) {
        String ref = userRef == null ? "" : userRef.trim().replaceFirst("^@", "");
        if (ref.isEmpty()) {
            throw new IllegalArgumentException("Укажите Telegram @username или номер телефона");
        }
        long cid = (companyId != null && companyId > 0) ? companyId : DEFAULT_SHOWCASE_COMPANY_ID;
        CabinetPrincipal p = provisionOrGetForCompany(cid, null, null, ref);
        String code = String.format("%06d", random.nextInt(1_000_000));
        Timestamp expires = Timestamp.from(Instant.now().plus(10, ChronoUnit.MINUTES));
        jdbc.update("""
                INSERT INTO saas.telegram_login_codes (user_ref, code, workspace_id, expires_at)
                VALUES (?, ?, ?, ?)
                """, ref.toLowerCase(Locale.ROOT), code, p.workspaceId(), expires);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("userRef", ref);
        out.put("expiresInMinutes", 10);
        out.put("devCode", code);
        return out;
    }

    @Transactional
    public Optional<CabinetPrincipal> verifyTelegramLoginCode(String userRef, String code) {
        if (userRef == null || code == null) return Optional.empty();
        String ref = userRef.trim().replaceFirst("^@", "").toLowerCase(Locale.ROOT);
        String c = code.trim();
        // Atomic single-use consume CTE with active-user check (prevents TOCTOU replay)
        List<Map<String, Object>> rows = jdbc.query("""
                WITH target AS (
                    SELECT t.id
                    FROM saas.telegram_login_codes t
                    JOIN saas.workspaces w ON w.id = t.workspace_id
                    LEFT JOIN saas.users u ON u.id = w.owner_user_id
                    WHERE t.user_ref = ? AND t.code = ?
                      AND t.used_at IS NULL AND t.expires_at > clock_timestamp()
                      AND COALESCE(u.is_active, TRUE) = TRUE
                    ORDER BY t.id DESC
                    LIMIT 1
                    FOR UPDATE OF t SKIP LOCKED
                ),
                consumed AS (
                    UPDATE saas.telegram_login_codes t
                    SET used_at = clock_timestamp()
                    FROM target
                    WHERE t.id = target.id AND t.used_at IS NULL
                    RETURNING t.workspace_id
                )
                SELECT c.workspace_id, w.company_id, COALESCE(w.owner_user_id, 0) AS uid, w.name
                FROM consumed c
                JOIN saas.workspaces w ON w.id = c.workspace_id
                """, (rs, i) -> Map.of(
                "workspaceId", rs.getLong("workspace_id"),
                "companyId", rs.getLong("company_id"),
                "userId", rs.getLong("uid"),
                "name", rs.getString("name")
        ), ref, c);
        if (rows.isEmpty()) return Optional.empty();

        Map<String, Object> r = rows.get(0);
        return Optional.of(new CabinetPrincipal(
                ((Number) r.get("userId")).longValue(),
                ((Number) r.get("workspaceId")).longValue(),
                ((Number) r.get("companyId")).longValue(),
                String.valueOf(r.get("name")),
                ref
        ));
    }

    private Map<String, Object> loadCompanyBasic(long companyId) {
        List<Map<String, Object>> list = jdbc.query("""
                SELECT id, name, city, address FROM app.platform_companies WHERE id = ?
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            m.put("name", rs.getString("name"));
            m.put("city", rs.getString("city"));
            m.put("address", rs.getString("address"));
            return m;
        }, companyId);
        return list.isEmpty() ? null : list.get(0);
    }

    private void seedDefaultWorkspaceData(long workspaceId, long companyId, int compLimit, int svcLimit, String defaultTgRef) {
        // 1. Seed own salon + top N competitors from competitive graph
        jdbc.update("""
                INSERT INTO saas.tracked_salons (workspace_id, company_id, role, distance_m, sort_order, source, is_active)
                VALUES (?, ?, 'OWN', 0, 0, 'AUTO', true)
                ON CONFLICT (workspace_id, company_id) DO NOTHING
                """, workspaceId, companyId);

        List<Map<String, Object>> comps = jdbc.query("""
                SELECT e.target_company_id, COALESCE(ROUND(e.distance_km * 1000), 0)::int AS dist_m, e.rank_order
                FROM collect.salon_competitor_edges e
                JOIN app.platform_companies c ON c.id = e.target_company_id
                WHERE e.source_company_id = ? AND c.is_active = TRUE
                ORDER BY e.service_overlap_pct DESC NULLS LAST,
                         e.shared_codes_count DESC NULLS LAST,
                         e.distance_km ASC NULLS LAST,
                         e.rank_order ASC,
                         e.target_company_id ASC
                LIMIT ?
                """, (rs, i) -> Map.of(
                "tid", rs.getLong("target_company_id"),
                "distM", rs.getInt("dist_m"),
                "rank", rs.getInt("rank_order")
        ), companyId, compLimit);

        List<Long> compIds = new ArrayList<>();
        int ord = 1;
        for (var c : comps) {
            long tid = ((Number) c.get("tid")).longValue();
            compIds.add(tid);
            jdbc.update("""
                    INSERT INTO saas.tracked_salons (workspace_id, company_id, role, distance_m, sort_order, source, is_active)
                    VALUES (?, ?, 'COMPETITOR', ?, ?, 'AUTO', true)
                    ON CONFLICT (workspace_id, company_id) DO NOTHING
                    """, workspaceId, tid, c.get("distM"), ord++);
        }

        // 2. Seed up to svcLimit own services ranked by confirmed matches across selected competitors (unified v4.0 matcher)
        List<Long> allSvcCompIds = new ArrayList<>();
        allSvcCompIds.add(companyId);
        allSvcCompIds.addAll(compIds);
        String inPlaceholders = String.join(",", Collections.nCopies(allSvcCompIds.size(), "?"));
        List<ServiceNameMatcher.Candidate> ownCands = new ArrayList<>();
        Map<Long, List<ServiceNameMatcher.Candidate>> compAllCands = new LinkedHashMap<>();
        for (long cid : compIds) compAllCands.put(cid, new ArrayList<>());

        jdbc.query("""
                SELECT id, company_id, name, COALESCE(category_name, '') AS category_name, canonical_code, cluster_code,
                       CASE WHEN COALESCE(price_min, 0) > 0 AND COALESCE(price_max, 0) > COALESCE(price_min, 0)
                            THEN (price_min + price_max) / 2.0
                            ELSE COALESCE(NULLIF(GREATEST(price_min, 0), 0), NULLIF(GREATEST(price_max, 0), 0)) END AS mid_price
                FROM collect.salon_services
                WHERE company_id IN (""" + inPlaceholders + """
                ) AND is_active = TRUE
                  AND (COALESCE(price_min, 0) > 0 OR COALESCE(price_max, 0) > 0)
                ORDER BY COALESCE(display_order, 9999) ASC, id ASC
                """, rs -> {
            long sid = rs.getLong("id");
            long cid = rs.getLong("company_id");
            double price = rs.getDouble("mid_price");
            if (rs.wasNull() || price <= 0) return;
            ServiceNameMatcher.Candidate cand = new ServiceNameMatcher.Candidate(
                    sid,
                    rs.getString("name"),
                    rs.getString("category_name"),
                    rs.getString("canonical_code"),
                    rs.getString("cluster_code"),
                    price
            );
            if (cid == companyId) {
                ownCands.add(cand);
            } else {
                compAllCands.computeIfAbsent(cid, k -> new ArrayList<>()).add(cand);
            }
        }, allSvcCompIds.toArray());

        Set<String> anchorCodes = new HashSet<>(jdbc.queryForList(
                "SELECT DISTINCT canonical_code FROM collect.service_taxonomy WHERE COALESCE(is_anchor, FALSE) = TRUE",
                String.class));
        List<ServiceNameMatcher.RankedService> ranked = ServiceNameMatcher.rankOwnServices(ownCands, compAllCands, anchorCodes);
        List<ServiceNameMatcher.RankedService> top = ServiceNameMatcher.selectDiverseTopServices(ranked, svcLimit);
        boolean hasAnyMatched = top.stream().anyMatch(r -> r.matchedCompsCount() > 0);
        boolean hasOwnCol = supportsOwnServiceId();

        int sOrd = 1;
        for (var r : top) {
            if (hasAnyMatched && r.matchedCompsCount() <= 0) continue;
            long sid = r.service().id();
            String code = "SVC:" + sid;
            String title = r.service().name() == null ? code : r.service().name().replaceAll("\\s+", " ").trim();
            if (hasOwnCol) {
                jdbc.update("""
                        INSERT INTO saas.tracked_services (workspace_id, canonical_code, title_ru, own_service_id, sort_order, is_active)
                        VALUES (?, ?, ?, ?, ?, true)
                        ON CONFLICT (workspace_id, canonical_code) DO UPDATE
                        SET title_ru = EXCLUDED.title_ru,
                            own_service_id = EXCLUDED.own_service_id,
                            sort_order = EXCLUDED.sort_order,
                            is_active = true
                        """, workspaceId, code, title, sid, sOrd++);
            } else {
                jdbc.update("""
                        INSERT INTO saas.tracked_services (workspace_id, canonical_code, title_ru, sort_order, is_active)
                        VALUES (?, ?, ?, ?, true)
                        ON CONFLICT (workspace_id, canonical_code) DO UPDATE
                        SET title_ru = EXCLUDED.title_ru,
                            sort_order = EXCLUDED.sort_order,
                            is_active = true
                        """, workspaceId, code, title, sOrd++);
            }
        }

        ensureMinimumDefaults(workspaceId, companyId, defaultTgRef);
    }

    private void ensureMinimumDefaults(long workspaceId, long companyId, String defaultTgRef) {
        jdbc.update("""
                INSERT INTO saas.notification_settings (workspace_id)
                VALUES (?)
                ON CONFLICT (workspace_id) DO NOTHING
                """, workspaceId);
        Integer recCnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM saas.workspace_recipients WHERE workspace_id = ? AND is_active = TRUE",
                Integer.class, workspaceId);
        if (recCnt == null || recCnt == 0) {
            jdbc.update("""
                    INSERT INTO saas.workspace_recipients (workspace_id, channel, recipient_ref, label, is_active)
                    VALUES (?, 'TELEGRAM', ?, 'Основной аккаунт владельца', true)
                    ON CONFLICT (workspace_id, channel, recipient_ref) DO NOTHING
                    """, workspaceId, "@" + defaultTgRef);
        }
    }
}
