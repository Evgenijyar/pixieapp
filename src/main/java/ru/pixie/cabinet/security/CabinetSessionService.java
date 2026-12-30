package ru.pixie.cabinet.security;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages long-lived server-side cabinet sessions ({@code saas.cabinet_sessions}, 60-day sliding refresh)
 * and Variant 2A standalone 6-digit Telegram bot login codes ({@code saas.cabinet_auth_challenges}).
 */
@Service
public class CabinetSessionService {

    private static final Logger log = LoggerFactory.getLogger(CabinetSessionService.class);

    public static final int CODE_TTL_MINUTES = 10;
    public static final int MAGIC_LINK_TTL_MINUTES = 15;
    public static final int QR_TTL_SECONDS = 300;
    private static final int RATE_LIMIT_MAX_ATTEMPTS_PER_IP = 10;
    private static final Duration RATE_LIMIT_IP_WINDOW = Duration.ofMinutes(5);
    private static final int RATE_LIMIT_MAX_ATTEMPTS_GLOBAL = 60;
    private static final Duration RATE_LIMIT_GLOBAL_WINDOW = Duration.ofMinutes(1);
    private static final int QR_CREATE_LIMIT_PER_IP = 20;
    private static final int QR_POLL_LIMIT_PER_IP = 180;
    private static final int REF_REQUEST_LIMIT_PER_IP = 5;
    private static final int MAX_RATE_LIMIT_MAP_SIZE = 10_000;
    private static final Duration SECONDARY_LIMIT_WINDOW = Duration.ofMinutes(15);

    private static final Set<String> TRIVIAL_CODES = Set.of(
            "000000", "111111", "222222", "333333", "444444",
            "555555", "666666", "777777", "888888", "999999",
            "123456", "654321", "012345", "543210"
    );

    public static final class RateLimitExceededException extends RuntimeException {
        public RateLimitExceededException(String message) {
            super(message);
        }
    }

    public record IssuedSession(
            String sessionUid,
            String accessToken,
            String refreshToken,
            long accessTtlSeconds,
            long refreshTtlSeconds,
            CabinetPrincipal principal
    ) {}

    public record IssuedBotCode(
            String code,
            String formattedCode,
            int expiresInMinutes,
            long userId,
            long workspaceId,
            String salonName
    ) {}

    public record QrChallenge(
            String qrToken,
            String pollSecret,
            String deepLink,
            String qrSvg,
            int expiresInSeconds
    ) {}

    public enum QrApproveStatus { APPROVED, NO_CABINET, EXPIRED }

    public record QrApproveResult(
            QrApproveStatus status,
            String salonName,
            Long workspaceId
    ) {}

    public record QrPollResult(
            String status, // PENDING | AUTHENTICATED | EXPIRED
            CabinetPrincipal principal
    ) {}

    public record PrincipalWithChat(
            CabinetPrincipal principal,
            long telegramChatId
    ) {}

    private final JdbcTemplate jdbc;
    private final CabinetJwtService jwtService;
    private final long sessionDays;
    private final long accessTtlSeconds;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Deque<Instant>> verifyAttemptsByIp = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Instant>> qrCreateByIp = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Instant>> qrPollByIp = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Instant>> refRequestByIp = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Instant> refCooldownByUserId = new ConcurrentHashMap<>();
    private final Deque<Instant> globalVerifyAttempts = new ArrayDeque<>();
    private volatile Boolean cabinetSessionsTableSupported;

    public boolean supportsCabinetSessionsTable() {
        Boolean cached = this.cabinetSessionsTableSupported;
        if (Boolean.TRUE.equals(cached)) return true;
        try {
            Integer cnt = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.tables
                    WHERE table_schema = 'saas' AND table_name = 'cabinet_sessions'
                    """, Integer.class);
            boolean ok = cnt != null && cnt > 0;
            if (ok) this.cabinetSessionsTableSupported = true;
            return ok;
        } catch (Exception ex) {
            return false;
        }
    }

    @Scheduled(fixedDelay = 3_600_000L, initialDelay = 120_000L)
    public void purgeExpiredAuthRecords() {
        try {
            int ch = jdbc.update("""
                    DELETE FROM saas.cabinet_auth_challenges
                    WHERE expires_at < clock_timestamp() - INTERVAL '24 hours'
                    """);
            int ml = jdbc.update("""
                    DELETE FROM saas.magic_links
                    WHERE expires_at < clock_timestamp() - INTERVAL '24 hours'
                    """);
            if (ch > 0 || ml > 0) {
                log.info("Purged expired auth records: challenges={}, magicLinks={}", ch, ml);
            }
        } catch (Exception ex) {
            log.debug("Skipped auth record purge: {}", ex.getMessage());
        }
    }

    public CabinetSessionService(
            JdbcTemplate jdbc,
            CabinetJwtService jwtService,
            @Value("${pixie.auth.session-days:60}") long sessionDays,
            @Value("${pixie.auth.access-ttl-minutes:30}") long accessTtlMinutes
    ) {
        this.jdbc = jdbc;
        this.jwtService = jwtService;
        this.sessionDays = Math.max(1L, sessionDays);
        this.accessTtlSeconds = Math.max(5L, accessTtlMinutes) * 60L;
    }

    // =========================================================================
    // 1. Long-lived Server-Side Sessions (60-day sliding refresh)
    // =========================================================================

    @Transactional
    public IssuedSession createSession(CabinetPrincipal principal, String userAgent, String ipHint) {
        if (principal == null || principal.userId() <= 0 || principal.workspaceId() <= 0) {
            throw new IllegalArgumentException("Некорректный пользователь или воркспейс для создания сессии");
        }
        String sessionUid = "ses_" + randomUrlToken(16);
        String rawRefresh = randomUrlToken(32);
        String refreshHash = sha256Hex(rawRefresh);
        long refreshTtlSec = sessionDays * 86400L;
        Timestamp expiresAt = Timestamp.from(Instant.now().plus(sessionDays, ChronoUnit.DAYS));
        String ua = truncate(userAgent, 290);
        String deviceLabel = deriveDeviceLabel(ua);
        String ip = truncate(ipHint, 60);

        jdbc.update("""
                INSERT INTO saas.cabinet_sessions (
                    session_uid, user_id, workspace_id, refresh_token_hash,
                    device_label, user_agent, ip_hint, last_used_at, expires_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, clock_timestamp(), ?)
                """, sessionUid, principal.userId(), principal.workspaceId(), refreshHash, deviceLabel, ua, ip, expiresAt);

        String accessToken = jwtService.issueTokenWithTtl(principal, accessTtlSeconds);
        return new IssuedSession(sessionUid, accessToken, rawRefresh, accessTtlSeconds, refreshTtlSec, principal);
    }

    /**
     * Validates a refresh cookie against {@code saas.cabinet_sessions} using a PostgreSQL data-modifying CTE,
     * verifies the user is still active ({@code u.is_active = TRUE}), slides expiry forward by 60 days,
     * and issues a fresh short-lived access JWT. Safe under concurrent browser prefetch requests.
     */
    @Transactional
    public Optional<IssuedSession> refreshSession(String rawRefreshToken, String userAgent, String ipHint) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) return Optional.empty();
        String refreshHash = sha256Hex(rawRefreshToken.trim());
        Timestamp newExpiresAt = Timestamp.from(Instant.now().plus(sessionDays, ChronoUnit.DAYS));
        long refreshTtlSec = sessionDays * 86400L;

        List<Map<String, Object>> rows = jdbc.query("""
                WITH renewed AS (
                    UPDATE saas.cabinet_sessions s
                    SET last_used_at = clock_timestamp(),
                        expires_at = ?,
                        ip_hint = COALESCE(NULLIF(?, ''), s.ip_hint)
                    FROM saas.workspaces w, saas.users u
                    WHERE s.refresh_token_hash = ?
                      AND s.revoked_at IS NULL
                      AND s.expires_at > clock_timestamp()
                      AND w.id = s.workspace_id
                      AND w.company_id IS NOT NULL
                      AND u.id = s.user_id
                      AND u.is_active = TRUE
                    RETURNING s.session_uid, s.user_id, s.workspace_id, w.company_id,
                              COALESCE(NULLIF(u.full_name, ''), w.name) AS display_name,
                              COALESCE(u.telegram_username, '') AS tg_user
                )
                SELECT session_uid, user_id, workspace_id, company_id, display_name, tg_user
                FROM renewed
                """, (rs, i) -> Map.of(
                "sessionUid", rs.getString("session_uid"),
                "userId", rs.getLong("user_id"),
                "workspaceId", rs.getLong("workspace_id"),
                "companyId", rs.getLong("company_id"),
                "displayName", rs.getString("display_name"),
                "tgUser", rs.getString("tg_user")
        ), newExpiresAt, truncate(ipHint, 60), refreshHash);

        if (rows.isEmpty()) return Optional.empty();
        Map<String, Object> r = rows.get(0);
        CabinetPrincipal principal = new CabinetPrincipal(
                ((Number) r.get("userId")).longValue(),
                ((Number) r.get("workspaceId")).longValue(),
                ((Number) r.get("companyId")).longValue(),
                String.valueOf(r.get("displayName")),
                String.valueOf(r.get("tgUser"))
        );
        String accessToken = jwtService.issueTokenWithTtl(principal, accessTtlSeconds);
        return Optional.of(new IssuedSession(
                String.valueOf(r.get("sessionUid")),
                accessToken,
                rawRefreshToken.trim(),
                accessTtlSeconds,
                refreshTtlSec,
                principal
        ));
    }

    @Transactional
    public void revokeByRefreshToken(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) return;
        String hash = sha256Hex(rawRefreshToken.trim());
        jdbc.update("""
                UPDATE saas.cabinet_sessions
                SET revoked_at = clock_timestamp()
                WHERE refresh_token_hash = ? AND revoked_at IS NULL
                """, hash);
    }

    @Transactional
    public int revokeAllForUser(long userId) {
        return jdbc.update("""
                UPDATE saas.cabinet_sessions
                SET revoked_at = clock_timestamp()
                WHERE user_id = ? AND revoked_at IS NULL
                """, userId);
    }

    public List<Map<String, Object>> listActiveSessions(long userId) {
        return jdbc.query("""
                SELECT session_uid, COALESCE(device_label, 'Браузер') AS device_label,
                       COALESCE(ip_hint, '') AS ip_hint,
                       created_at, last_used_at, expires_at
                FROM saas.cabinet_sessions
                WHERE user_id = ? AND revoked_at IS NULL AND expires_at > clock_timestamp()
                ORDER BY last_used_at DESC
                LIMIT 20
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sessionUid", rs.getString("session_uid"));
            m.put("deviceLabel", rs.getString("device_label"));
            m.put("ipHint", rs.getString("ip_hint"));
            m.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
            m.put("lastUsedAt", rs.getTimestamp("last_used_at").toInstant().toString());
            m.put("expiresAt", rs.getTimestamp("expires_at").toInstant().toString());
            return m;
        }, userId);
    }

    // =========================================================================
    // 2. Variant 2A: Standalone 6-digit Telegram Bot Login Code (no login/phone)
    // =========================================================================

    /**
     * Issues a globally unique 6-digit Variant 2A login code backed by the partial UNIQUE index
     * {@code uq_saas_auth_challenges_active_bot_code}. Retries on duplicate key collision and never
     * inserts an unchecked code.
     */
    @Transactional
    public IssuedBotCode issueBotLoginCode(long userId, long workspaceId, Long telegramChatId) {
        if (userId <= 0 || workspaceId <= 0) {
            throw new IllegalArgumentException("Некорректный пользователь или воркспейс");
        }
        String salonName = jdbc.query(
                "SELECT name FROM saas.workspaces WHERE id = ?",
                rs -> rs.next() ? rs.getString("name") : "Ваш салон",
                workspaceId
        );

        // Expire previous active codes strictly for this user (avoids cross-tenant row locks)
        jdbc.update("""
                UPDATE saas.cabinet_auth_challenges
                SET status = 'EXPIRED'
                WHERE mode = 'BOT_CODE' AND status = 'PENDING' AND user_id = ?
                """, userId);

        Timestamp expiresAt = Timestamp.from(Instant.now().plus(CODE_TTL_MINUTES, ChronoUnit.MINUTES));
        for (int attempt = 0; attempt < 16; attempt++) {
            String candidate = String.format("%06d", random.nextInt(1_000_000));
            if (TRIVIAL_CODES.contains(candidate)) continue;
            String challengeToken = "chl_" + randomUrlToken(18);
            int inserted = jdbc.update("""
                    INSERT INTO saas.cabinet_auth_challenges (
                        challenge_token, short_code, mode, status,
                        user_id, workspace_id, telegram_chat_id, expires_at
                    ) VALUES (?, ?, 'BOT_CODE', 'PENDING', ?, ?, ?, ?)
                    ON CONFLICT (short_code) WHERE mode = 'BOT_CODE' AND status = 'PENDING' AND short_code IS NOT NULL
                    DO NOTHING
                    """, challengeToken, candidate, userId, workspaceId, telegramChatId, expiresAt);
            if (inserted == 1) {
                String formatted = candidate.substring(0, 3) + " " + candidate.substring(3);
                log.info("Issued Variant 2A 6-digit login code for userId={}, workspaceId={}", userId, workspaceId);
                return new IssuedBotCode(candidate, formatted, CODE_TTL_MINUTES, userId, workspaceId, salonName);
            }
        }
        throw new IllegalStateException("Не удалось сгенерировать уникальный 6-значный код. Повторите попытку.");
    }

    /**
     * Atomically verifies and consumes a standalone 6-digit Variant 2A code using a PostgreSQL-valid
     * data-modifying CTE (no invalid FROM-join alias reference), enforces both per-IP and global rate limits,
     * and checks {@code u.is_active = TRUE}.
     */
    @Transactional
    public Optional<CabinetPrincipal> consumeBotLoginCode(String rawCode, String ipHint) {
        String ipKey = (ipHint == null || ipHint.isBlank()) ? "unknown" : ipHint.trim();
        enforceRateLimit(ipKey);

        if (rawCode == null) return Optional.empty();
        String digits = rawCode.replaceAll("[^0-9]", "");
        if (digits.length() != 6) return Optional.empty();

        List<Map<String, Object>> rows = jdbc.query("""
                WITH consumed AS (
                    UPDATE saas.cabinet_auth_challenges c
                    SET status = 'CONSUMED',
                        consumed_at = clock_timestamp(),
                        ip_hint = ?
                    FROM saas.workspaces w, saas.users u
                    WHERE c.id = (
                        SELECT id FROM saas.cabinet_auth_challenges
                        WHERE short_code = ?
                          AND mode = 'BOT_CODE'
                          AND status = 'PENDING'
                          AND expires_at > clock_timestamp()
                        ORDER BY id DESC
                        LIMIT 1
                        FOR UPDATE SKIP LOCKED
                    )
                      AND w.id = c.workspace_id
                      AND w.company_id IS NOT NULL
                      AND u.id = COALESCE(c.user_id, w.owner_user_id)
                      AND u.is_active = TRUE
                    RETURNING u.id AS user_id,
                              c.workspace_id,
                              w.company_id,
                              COALESCE(NULLIF(u.full_name, ''), w.name) AS display_name,
                              COALESCE(u.telegram_username, '') AS tg_user
                )
                SELECT user_id, workspace_id, company_id, display_name, tg_user
                FROM consumed
                """, (rs, i) -> Map.of(
                "userId", rs.getLong("user_id"),
                "workspaceId", rs.getLong("workspace_id"),
                "companyId", rs.getLong("company_id"),
                "displayName", rs.getString("display_name"),
                "tgUser", rs.getString("tg_user")
        ), truncate(ipKey, 60), digits);

        if (rows.isEmpty()) return Optional.empty();
        Map<String, Object> r = rows.get(0);
        return Optional.of(new CabinetPrincipal(
                ((Number) r.get("userId")).longValue(),
                ((Number) r.get("workspaceId")).longValue(),
                ((Number) r.get("companyId")).longValue(),
                String.valueOf(r.get("displayName")),
                String.valueOf(r.get("tgUser"))
        ));
    }

    /**
     * Atomically consumes a one-time Magic Link token via PostgreSQL CTE and verifies active user.
     */
    @Transactional
    public Optional<CabinetPrincipal> consumeMagicLinkAtomic(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        List<Map<String, Object>> rows = jdbc.query("""
                WITH consumed AS (
                    UPDATE saas.magic_links m
                    SET used_at = clock_timestamp()
                    FROM saas.workspaces w, saas.users u
                    WHERE m.token = ?
                      AND m.used_at IS NULL
                      AND m.expires_at > clock_timestamp()
                      AND w.id = m.workspace_id
                      AND w.company_id IS NOT NULL
                      AND u.id = COALESCE(m.user_id, w.owner_user_id)
                      AND u.is_active = TRUE
                    RETURNING u.id AS user_id,
                              m.workspace_id,
                              w.company_id,
                              COALESCE(NULLIF(u.full_name, ''), w.name) AS display_name,
                              COALESCE(u.telegram_username, '') AS tg_user
                )
                SELECT user_id, workspace_id, company_id, display_name, tg_user
                FROM consumed
                """, (rs, i) -> Map.of(
                "userId", rs.getLong("user_id"),
                "workspaceId", rs.getLong("workspace_id"),
                "companyId", rs.getLong("company_id"),
                "displayName", rs.getString("display_name"),
                "tgUser", rs.getString("tg_user")
        ), token.trim());

        if (rows.isEmpty()) return Optional.empty();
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
        if (userId <= 0 || workspaceId <= 0) {
            throw new IllegalArgumentException("Некорректный пользователь или воркспейс");
        }
        String token = randomUrlToken(24);
        Timestamp expires = Timestamp.from(Instant.now().plus(MAGIC_LINK_TTL_MINUTES, ChronoUnit.MINUTES));
        jdbc.update("""
                INSERT INTO saas.magic_links (token, user_id, workspace_id, expires_at)
                VALUES (?, ?, ?, ?)
                """, token, userId, workspaceId, expires);
        return token;
    }

    /**
     * Resolves an existing active user/workspace. When multiple identifiers are supplied
     * (e.g., {@code telegramChatId} AND {@code workspaceId}), enforces that ALL supplied
     * identifiers belong to the exact same tenant to prevent cross-tenant identifier mismatch.
     */
    public Optional<CabinetPrincipal> findExistingPrincipal(Long telegramChatId, Long workspaceId, Long companyId) {
        boolean hasTg = telegramChatId != null && telegramChatId > 0;
        boolean hasWs = workspaceId != null && workspaceId > 0;
        boolean hasCid = companyId != null && companyId > 0;
        if (!hasTg && !hasWs && !hasCid) return Optional.empty();

        StringBuilder sql = new StringBuilder("""
                SELECT u.id AS uid, w.id AS wid, w.company_id AS cid,
                       COALESCE(NULLIF(u.full_name, ''), w.name) AS dname,
                       COALESCE(u.telegram_username, '') AS tgu
                FROM saas.workspaces w
                JOIN saas.users u ON u.id = w.owner_user_id AND u.is_active = TRUE
                WHERE w.company_id IS NOT NULL
                """);
        List<Object> args = new ArrayList<>();
        if (hasWs) {
            sql.append(" AND w.id = ?");
            args.add(workspaceId);
        }
        if (hasTg) {
            sql.append(" AND u.telegram_chat_id = ?");
            args.add(telegramChatId);
        }
        if (hasCid) {
            sql.append(" AND w.company_id = ?");
            args.add(companyId);
        }
        sql.append(" ORDER BY w.updated_at DESC, w.id DESC LIMIT 1");

        List<CabinetPrincipal> rows = jdbc.query(sql.toString(), (rs, i) -> new CabinetPrincipal(
                rs.getLong("uid"), rs.getLong("wid"), rs.getLong("cid"),
                rs.getString("dname"), rs.getString("tgu")
        ), args.toArray());
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    // =========================================================================
    // 4. QR Code Auto-Login (Desktop PC <-> Phone Telegram Bot)
    // =========================================================================

    public QrChallenge createQrChallenge(String botUsername, String userAgent, String clientIp) {
        String ipKey = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        enforceSlidingBucketLimit(qrCreateByIp, ipKey, QR_CREATE_LIMIT_PER_IP, SECONDARY_LIMIT_WINDOW,
                "Слишком много запросов QR-кода. Подождите несколько минут.");

        String cleanBot = (botUsername == null || botUsername.isBlank())
                ? "pixie_smartbot"
                : botUsername.trim().replaceFirst("^@+", "");
        String qrToken = randomUrlToken(24); // 32 chars -> "qr_" + qrToken = 35 chars (within Telegram 64-char /start limit)
        String tokenHash = sha256Hex("qr:" + qrToken);
        String pollSecret = jwtService.hmacUrlSafe("qrpoll:" + qrToken);
        String deepLink = "https://t.me/" + cleanBot + "?start=qr_" + qrToken;
        String qrSvg = renderQrSvg(deepLink);
        Timestamp expiresAt = Timestamp.from(Instant.now().plusSeconds(QR_TTL_SECONDS));

        jdbc.update("""
                INSERT INTO saas.cabinet_auth_challenges (
                    challenge_token, mode, status, device_label, ip_hint, expires_at
                ) VALUES (?, 'QR_LOGIN', 'PENDING', ?, ?, ?)
                """, tokenHash, deriveDeviceLabel(userAgent), truncate(ipKey, 60), expiresAt);

        return new QrChallenge(qrToken, pollSecret, deepLink, qrSvg, QR_TTL_SECONDS);
    }

    /**
     * Called internally by LineFlow when a verified Telegram user opens {@code /start qr_<token>}.
     */
    @Transactional
    public QrApproveResult approveQrChallenge(String qrToken, long telegramChatId) {
        if (qrToken == null || qrToken.isBlank() || telegramChatId <= 0) {
            return new QrApproveResult(QrApproveStatus.EXPIRED, null, null);
        }
        Optional<CabinetPrincipal> opt = findExistingPrincipal(telegramChatId, null, null);
        if (opt.isEmpty()) {
            return new QrApproveResult(QrApproveStatus.NO_CABINET, null, null);
        }
        CabinetPrincipal p = opt.get();
        String tokenHash = sha256Hex("qr:" + qrToken.trim());

        int updated = jdbc.update("""
                UPDATE saas.cabinet_auth_challenges
                SET status = 'APPROVED',
                    user_id = ?,
                    workspace_id = ?,
                    telegram_chat_id = ?,
                    approved_at = clock_timestamp()
                WHERE challenge_token = ?
                  AND mode = 'QR_LOGIN'
                  AND status = 'PENDING'
                  AND expires_at > clock_timestamp()
                """, p.userId(), p.workspaceId(), telegramChatId, tokenHash);

        if (updated == 0) {
            return new QrApproveResult(QrApproveStatus.EXPIRED, null, null);
        }
        String salonName = jdbc.query(
                "SELECT COALESCE(NULLIF(w.name, ''), c.name, 'Салон #' || w.company_id) FROM saas.workspaces w LEFT JOIN app.platform_companies c ON c.id = w.company_id WHERE w.id = ?",
                rs -> rs.next() ? rs.getString(1) : p.displayName(),
                p.workspaceId()
        );
        return new QrApproveResult(QrApproveStatus.APPROVED, salonName, p.workspaceId());
    }

    /**
     * Polled by the desktop browser that generated the QR code. Requires matching server-bound {@code pollSecret}
     * so intercepting the QR image alone cannot hijack the session.
     */
    @Transactional
    public QrPollResult pollQrChallenge(String qrToken, String pollSecret) {
        if (qrToken == null || qrToken.isBlank() || pollSecret == null || pollSecret.isBlank()) {
            return new QrPollResult("EXPIRED", null);
        }
        String cleanToken = qrToken.trim();
        if (!jwtService.verifyHmacUrlSafe("qrpoll:" + cleanToken, pollSecret)) {
            return new QrPollResult("EXPIRED", null);
        }
        String tokenHash = sha256Hex("qr:" + cleanToken);

        List<CabinetPrincipal> consumed = jdbc.query("""
                WITH hit AS (
                    UPDATE saas.cabinet_auth_challenges c
                    SET status = 'CONSUMED',
                        consumed_at = clock_timestamp()
                    WHERE c.challenge_token = ?
                      AND c.mode = 'QR_LOGIN'
                      AND c.status = 'APPROVED'
                      AND c.expires_at > clock_timestamp()
                      AND c.user_id IS NOT NULL
                      AND c.workspace_id IS NOT NULL
                    RETURNING c.user_id, c.workspace_id
                )
                SELECT h.user_id AS uid,
                       h.workspace_id AS wid,
                       w.company_id AS cid,
                       COALESCE(NULLIF(u.full_name, ''), NULLIF(w.name, ''), NULLIF(u.telegram_username, ''), 'Владелец') AS dname,
                       COALESCE(u.telegram_username, '') AS tgu
                FROM hit h
                JOIN saas.workspaces w ON w.id = h.workspace_id AND w.company_id IS NOT NULL
                JOIN saas.users u ON u.id = h.user_id AND u.is_active = TRUE
                """, (rs, i) -> new CabinetPrincipal(
                rs.getLong("uid"), rs.getLong("wid"), rs.getLong("cid"),
                rs.getString("dname"), rs.getString("tgu")
        ), tokenHash);

        if (!consumed.isEmpty()) {
            return new QrPollResult("AUTHENTICATED", consumed.get(0));
        }

        List<String> states = jdbc.query("""
                SELECT CASE WHEN expires_at <= clock_timestamp() THEN 'EXPIRED' ELSE status END AS st
                FROM saas.cabinet_auth_challenges
                WHERE challenge_token = ? AND mode = 'QR_LOGIN'
                LIMIT 1
                """, (rs, i) -> rs.getString("st"), tokenHash);
        if (states.isEmpty() || !"PENDING".equals(states.get(0))) {
            return new QrPollResult("EXPIRED", null);
        }
        return new QrPollResult("PENDING", null);
    }

    // =========================================================================
    // 5. Lookup existing active user by Telegram @username or Phone
    // =========================================================================

    public void enforceQrPollRateLimit(String clientIp) {
        String ipKey = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        enforceSlidingBucketLimit(qrPollByIp, ipKey, QR_POLL_LIMIT_PER_IP, Duration.ofMinutes(1),
                "Слишком частые запросы проверки QR-кода.");
    }

    public boolean tryAcquireUserRefCooldown(long userId) {
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(60);
        boolean[] allowed = { false };
        refCooldownByUserId.compute(userId, (k, prev) -> {
            if (prev == null || prev.isBefore(cutoff)) {
                allowed[0] = true;
                return now;
            }
            return prev;
        });
        if (refCooldownByUserId.size() > MAX_RATE_LIMIT_MAP_SIZE) {
            refCooldownByUserId.entrySet().removeIf(e -> e.getValue().isBefore(cutoff));
            if (refCooldownByUserId.size() > MAX_RATE_LIMIT_MAP_SIZE) {
                int toDrop = refCooldownByUserId.size() - MAX_RATE_LIMIT_MAP_SIZE;
                var it = refCooldownByUserId.keySet().iterator();
                while (it.hasNext() && toDrop-- > 0) {
                    it.next();
                    it.remove();
                }
            }
        }
        return allowed[0];
    }

    public void enforceRefRequestRateLimit(String clientIp) {
        String ipKey = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        enforceSlidingBucketLimit(refRequestByIp, ipKey, REF_REQUEST_LIMIT_PER_IP, SECONDARY_LIMIT_WINDOW,
                "Слишком много запросов кода. Подождите 15 минут.");
    }

    public Optional<PrincipalWithChat> findPrincipalByTelegramRef(String rawRef) {
        if (rawRef == null || rawRef.isBlank()) return Optional.empty();
        String trimmed = rawRef.trim();
        String digits = trimmed.replaceAll("\\D", "");
        boolean looksLikePhone = digits.length() >= 10 && digits.length() <= 15 && !trimmed.startsWith("@");

        if (looksLikePhone) {
            String last10 = digits.length() >= 10 ? digits.substring(digits.length() - 10) : digits;
            String v7 = "7" + last10;
            String v8 = "8" + last10;
            List<PrincipalWithChat> rows = jdbc.query("""
                    SELECT u.id AS uid,
                           w.id AS wid,
                           w.company_id AS cid,
                           COALESCE(NULLIF(u.full_name, ''), NULLIF(w.name, ''), NULLIF(u.telegram_username, ''), 'Владелец') AS dname,
                           COALESCE(u.telegram_username, '') AS tgu,
                           u.telegram_chat_id AS tg_chat
                    FROM saas.users u
                    JOIN saas.workspaces w ON w.owner_user_id = u.id AND w.company_id IS NOT NULL
                    WHERE u.is_active = TRUE
                      AND u.telegram_chat_id IS NOT NULL
                      AND regexp_replace(COALESCE(u.phone, ''), '[^0-9]', '', 'g') IN (?, ?, ?, ?)
                    ORDER BY w.updated_at DESC, w.id DESC
                    LIMIT 1
                    """, (rs, i) -> new PrincipalWithChat(
                    new CabinetPrincipal(rs.getLong("uid"), rs.getLong("wid"), rs.getLong("cid"),
                            rs.getString("dname"), rs.getString("tgu")),
                    rs.getLong("tg_chat")
            ), v7, v8, last10, digits);
            return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
        }

        String normUser = trimmed.replaceFirst("^@+", "").toLowerCase(Locale.ROOT);
        if (normUser.isBlank() || normUser.length() > 64) return Optional.empty();
        List<PrincipalWithChat> rows = jdbc.query("""
                SELECT u.id AS uid,
                       w.id AS wid,
                       w.company_id AS cid,
                       COALESCE(NULLIF(u.full_name, ''), NULLIF(w.name, ''), NULLIF(u.telegram_username, ''), 'Владелец') AS dname,
                       COALESCE(u.telegram_username, '') AS tgu,
                       u.telegram_chat_id AS tg_chat
                FROM saas.users u
                JOIN saas.workspaces w ON w.owner_user_id = u.id AND w.company_id IS NOT NULL
                WHERE u.is_active = TRUE
                  AND u.telegram_chat_id IS NOT NULL
                  AND LOWER(TRIM(LEADING '@' FROM COALESCE(u.telegram_username, ''))) = ?
                ORDER BY w.updated_at DESC, w.id DESC
                LIMIT 1
                """, (rs, i) -> new PrincipalWithChat(
                new CabinetPrincipal(rs.getLong("uid"), rs.getLong("wid"), rs.getLong("cid"),
                        rs.getString("dname"), rs.getString("tgu")),
                rs.getLong("tg_chat")
        ), normUser);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public static String renderQrSvg(String content) {
        try {
            Map<EncodeHintType, Object> hints = Map.of(
                    EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                    EncodeHintType.MARGIN, 2,
                    EncodeHintType.CHARACTER_SET, "UTF-8"
            );
            BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            StringBuilder path = new StringBuilder(w * h);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (matrix.get(x, y)) {
                        path.append('M').append(x).append(',').append(y).append("h1v1h-1z");
                    }
                }
            }
            return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + w + " " + h
                    + "\" shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"QR-код для входа через Telegram\">"
                    + "<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>"
                    + "<path fill=\"#0f172a\" d=\"" + path + "\"/>"
                    + "</svg>";
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate QR SVG", e);
        }
    }

    private void enforceSlidingBucketLimit(
            ConcurrentHashMap<String, Deque<Instant>> store,
            String ipKey,
            int maxAttempts,
            Duration window,
            String errorMsg
    ) {
        Instant now = Instant.now();
        Instant cutoff = now.minus(window);
        Deque<Instant> bucket = store.computeIfAbsent(ipKey, k -> new ArrayDeque<>());
        synchronized (bucket) {
            while (!bucket.isEmpty() && bucket.peekFirst().isBefore(cutoff)) {
                bucket.pollFirst();
            }
            if (bucket.size() >= maxAttempts) {
                throw new RateLimitExceededException(errorMsg);
            }
            bucket.addLast(now);
        }
        if (store.size() > MAX_RATE_LIMIT_MAP_SIZE) {
            pruneBoundedMap(store, cutoff);
        }
    }

    private static void pruneBoundedMap(ConcurrentHashMap<String, Deque<Instant>> store, Instant cutoff) {
        store.entrySet().removeIf(entry -> {
            Deque<Instant> q = entry.getValue();
            synchronized (q) {
                while (!q.isEmpty() && q.peekFirst().isBefore(cutoff)) q.pollFirst();
                return q.isEmpty();
            }
        });
        // Hard cap against distributed IP floods exhausting -Xmx256m heap
        if (store.size() > MAX_RATE_LIMIT_MAP_SIZE) {
            int toDrop = store.size() - MAX_RATE_LIMIT_MAP_SIZE;
            var it = store.keySet().iterator();
            while (it.hasNext() && toDrop-- > 0) {
                it.next();
                it.remove();
            }
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    void enforceRateLimit(String ipKey) {
        Instant now = Instant.now();

        // 1. Per-IP sliding window FIRST so a single abusive IP cannot exhaust the global budget for others
        Instant ipCutoff = now.minus(RATE_LIMIT_IP_WINDOW);
        Deque<Instant> bucket = verifyAttemptsByIp.computeIfAbsent(ipKey, k -> new ArrayDeque<>());
        synchronized (bucket) {
            while (!bucket.isEmpty() && bucket.peekFirst().isBefore(ipCutoff)) {
                bucket.pollFirst();
            }
            if (bucket.size() >= RATE_LIMIT_MAX_ATTEMPTS_PER_IP) {
                throw new RateLimitExceededException("Слишком много попыток ввода кода. Подождите 5 минут.");
            }
            bucket.addLast(now);
        }

        // 2. Global cross-IP circuit breaker (protects 10^6 code space against distributed guessing)
        Instant globalCutoff = now.minus(RATE_LIMIT_GLOBAL_WINDOW);
        synchronized (globalVerifyAttempts) {
            while (!globalVerifyAttempts.isEmpty() && globalVerifyAttempts.peekFirst().isBefore(globalCutoff)) {
                globalVerifyAttempts.pollFirst();
            }
            if (globalVerifyAttempts.size() >= RATE_LIMIT_MAX_ATTEMPTS_GLOBAL) {
                throw new RateLimitExceededException("Слишком много попыток входа. Попробуйте через минуту.");
            }
            globalVerifyAttempts.addLast(now);
        }

        if (verifyAttemptsByIp.size() > MAX_RATE_LIMIT_MAP_SIZE) {
            pruneBoundedMap(verifyAttemptsByIp, ipCutoff);
        }
    }

    public static String deriveDeviceLabel(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) return "Браузер";
        String ua = userAgent.toLowerCase(Locale.ROOT);
        String browser = ua.contains("edg/") ? "Edge"
                : ua.contains("yabrowser") ? "Яндекс Браузер"
                : ua.contains("opr/") || ua.contains("opera") ? "Opera"
                : ua.contains("firefox") ? "Firefox"
                : ua.contains("chrome") ? "Chrome"
                : ua.contains("safari") ? "Safari"
                : "Браузер";
        String os = ua.contains("windows") ? "Windows"
                : ua.contains("mac os") || ua.contains("macintosh") ? "macOS"
                : ua.contains("iphone") || ua.contains("ipad") ? "iOS"
                : ua.contains("android") ? "Android"
                : ua.contains("linux") ? "Linux"
                : "";
        return os.isEmpty() ? browser : (browser + " · " + os);
    }

    public static String sha256Hex(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private String randomUrlToken(int byteLen) {
        byte[] buf = new byte[byteLen];
        random.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }
}
