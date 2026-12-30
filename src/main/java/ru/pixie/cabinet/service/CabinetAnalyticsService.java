package ru.pixie.cabinet.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import ru.pixie.cabinet.model.TariffCatalog;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class CabinetAnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(CabinetAnalyticsService.class);
    private static final DateTimeFormatter DD_MM = DateTimeFormatter.ofPattern("dd.MM");
    private static final DateTimeFormatter DD_MM_YYYY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final String[] DOW_RU = {"", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
    private static final long CACHE_TTL_MS = 120_000L;
    private static final long TAXONOMY_TTL_MS = 600_000L;
    private static final int MAX_CACHE_ENTRIES = 200;
    private static final int MAX_WORKSPACE_GEN_ENTRIES = 5_000;
    private static final long PDF_GEN_COOLDOWN_MS = 30_000L;

    private record CacheEntry(long expiresAtMs, long insertedAtMs, Map<String, Object> payload) {}
    private record TaxonomySnapshot(long expiresAtMs, Map<String, String> titles, Map<String, String> clusters, Set<String> anchorCodes) {}

    private final java.util.concurrent.ConcurrentHashMap<String, CacheEntry> sectionCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<Map<String, Object>>> inFlight = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.atomic.AtomicLong> workspaceGen = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, Long> pdfLastRequestedAt = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<Long> pdfInFlightWorkspaces = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicBoolean pruning = new java.util.concurrent.atomic.AtomicBoolean(false);
    private volatile TaxonomySnapshot taxonomyCache;
    private final Object taxonomyLock = new Object();

    private long currentWorkspaceGen(long workspaceId) {
        var counter = workspaceGen.get(workspaceId);
        return counter == null ? 0L : counter.get();
    }

    private Map<String, Object> cached(long workspaceId, String section, java.util.function.Supplier<Map<String, Object>> loader) {
        // Bypass cache when called inside an active write transaction so uncommitted data is never cached
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return loader.get();
        }
        String key = workspaceId + ":" + section;
        long now = System.currentTimeMillis();
        CacheEntry existing = sectionCache.get(key);
        if (existing != null && existing.expiresAtMs() > now) {
            return existing.payload();
        }

        // Singleflight coalescing: only 1 thread computes per uncached key; concurrent callers share the result
        var promise = new java.util.concurrent.CompletableFuture<Map<String, Object>>();
        var prev = inFlight.putIfAbsent(key, promise);
        if (prev != null) {
            try {
                return prev.get(30L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException ee) {
                if (ee.getCause() instanceof RuntimeException re) throw re;
                throw new IllegalStateException(ee.getCause());
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Запрос прерван", ie);
            } catch (java.util.concurrent.TimeoutException te) {
                throw new IllegalStateException("Превышено время ожидания загрузки раздела", te);
            }
        }
        long genBefore = currentWorkspaceGen(workspaceId);
        try {
            Map<String, Object> fresh = loader.get();
            long doneAt = System.currentTimeMillis();
            if (currentWorkspaceGen(workspaceId) == genBefore) {
                sectionCache.put(key, new CacheEntry(doneAt + CACHE_TTL_MS, doneAt, fresh));
                if (sectionCache.size() > MAX_CACHE_ENTRIES) {
                    pruneCache(doneAt);
                }
            }
            promise.complete(fresh);
            return fresh;
        } catch (Throwable t) {
            promise.completeExceptionally(t);
            throw t;
        } finally {
            inFlight.remove(key, promise);
        }
    }

    private void pruneCache(long now) {
        if (!pruning.compareAndSet(false, true)) return;
        try {
            sectionCache.entrySet().removeIf(e -> e.getValue().expiresAtMs() <= now);
            if (sectionCache.size() > MAX_CACHE_ENTRIES) {
                int toDrop = sectionCache.size() - (int) (MAX_CACHE_ENTRIES * 0.75);
                sectionCache.entrySet().stream()
                        .sorted(Comparator.comparingLong(e -> e.getValue().insertedAtMs()))
                        .limit(Math.max(1, toDrop))
                        .map(Map.Entry::getKey)
                        .forEach(sectionCache::remove);
            }
        } finally {
            pruning.set(false);
        }
    }

    public int getCacheSize() {
        return sectionCache.size();
    }

    public void evictWorkspace(long workspaceId) {
        Runnable clear = () -> {
            workspaceGen.computeIfAbsent(workspaceId, k -> new java.util.concurrent.atomic.AtomicLong()).incrementAndGet();
            if (workspaceGen.size() > MAX_WORKSPACE_GEN_ENTRIES) {
                int drop = workspaceGen.size() - MAX_WORKSPACE_GEN_ENTRIES;
                var it = workspaceGen.keySet().iterator();
                while (it.hasNext() && drop-- > 0) {
                    Long k = it.next();
                    if (!k.equals(workspaceId)) it.remove();
                }
            }
            String prefix = workspaceId + ":";
            sectionCache.keySet().removeIf(k -> k.startsWith(prefix));
            inFlight.keySet().removeIf(k -> k.startsWith(prefix));
        };
        clear.run();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    clear.run();
                }
            });
        }
    }

    private volatile Boolean hasOwnServiceIdCol;
    private volatile Boolean hasNotifTimezoneCol;
    private volatile Boolean hasV31MatchingSchema;

    private boolean supportsV31Matching() {
        if (Boolean.TRUE.equals(hasV31MatchingSchema)) return true;
        boolean ok = hasColumn("workspaces", "rematch_needed") && hasColumn("anchor_pairs", "match_source");
        if (ok) hasV31MatchingSchema = true;
        return ok;
    }

    private void markRematchNeededInTx(long workspaceId) {
        if (supportsV31Matching()) {
            jdbc.update("UPDATE saas.workspaces SET rematch_needed = true, updated_at = clock_timestamp() WHERE id = ?", workspaceId);
        }
    }

    private boolean ensureWorkspaceMatchesFresh(long workspaceId, List<Long> activeCompIds) {
        if (!supportsV31Matching()) return true;
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT rematch_needed, rematched_at, COALESCE(matched_competitors_sig, '') AS sig
                FROM saas.workspaces WHERE id = ?
                """, workspaceId);
        if (rows.isEmpty()) return true;
        Map<String, Object> r = rows.get(0);
        String curSig = activeCompIds == null ? "" : activeCompIds.stream()
                .filter(id -> id != null && id > 0)
                .distinct()
                .sorted()
                .map(String::valueOf)
                .collect(java.util.stream.Collectors.joining(","));
        boolean stale = Boolean.TRUE.equals(r.get("rematch_needed"))
                || r.get("rematched_at") == null
                || !curSig.equals(String.valueOf(r.get("sig")));
        if (!stale) return true;
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            log.warn("Skipped synchronous PixieCore rematch inside active write transaction for workspace={}", workspaceId);
            return false;
        }
        if (matchingClient == null) return false;
        return matchingClient.requestRematch(workspaceId, false);
    }

    private boolean hasColumn(String tableName, String columnName) {
        Integer cnt = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = 'saas' AND table_name = ? AND column_name = ?
                """, Integer.class, tableName, columnName);
        return cnt != null && cnt > 0;
    }

    private boolean supportsOwnServiceId() {
        if (Boolean.TRUE.equals(hasOwnServiceIdCol)) return true;
        boolean ok = hasColumn("tracked_services", "own_service_id");
        if (ok) hasOwnServiceIdCol = true;
        return ok;
    }

    private boolean supportsNotifTimezone() {
        if (Boolean.TRUE.equals(hasNotifTimezoneCol)) return true;
        boolean ok = hasColumn("notification_settings", "timezone");
        if (ok) hasNotifTimezoneCol = true;
        return ok;
    }

    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private TaxonomySnapshot loadServiceTaxonomy() {
        long now = System.currentTimeMillis();
        TaxonomySnapshot snap = this.taxonomyCache;
        if (snap != null && snap.expiresAtMs() > now) {
            return snap;
        }
        synchronized (taxonomyLock) {
            snap = this.taxonomyCache;
            if (snap != null && snap.expiresAtMs() > now) {
                return snap;
            }
            Map<String, String> titles = new HashMap<>();
            Map<String, String> clusters = new HashMap<>();
            Set<String> anchorCodes = new HashSet<>();
            jdbc.query("""
                    SELECT canonical_code,
                           MIN(title_ru) AS t,
                           MIN(cluster_code) AS cl,
                           BOOL_OR(COALESCE(is_anchor, FALSE)) AS is_anchor
                    FROM collect.service_taxonomy
                    GROUP BY canonical_code
                    """, rs -> {
                String code = rs.getString("canonical_code");
                titles.put(code, cleanTitle(rs.getString("t")));
                clusters.put(code, rs.getString("cl"));
                if (rs.getBoolean("is_anchor")) {
                    anchorCodes.add(code);
                }
            });
            snap = new TaxonomySnapshot(
                    System.currentTimeMillis() + TAXONOMY_TTL_MS,
                    Collections.unmodifiableMap(titles),
                    Collections.unmodifiableMap(clusters),
                    Collections.unmodifiableSet(anchorCodes)
            );
            this.taxonomyCache = snap;
            return snap;
        }
    }

    private final JdbcTemplate jdbc;
    private final PixieCoreMatchingClient matchingClient;
    private final TransactionTemplate txTemplate;
    private final String pixieCoreUrl;
    private final String integrationApiKey;
    private final String adminUser;
    private final String adminPass;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Autowired
    public CabinetAnalyticsService(
            JdbcTemplate jdbc,
            @Autowired(required = false) PixieCoreMatchingClient matchingClient,
            @Autowired(required = false) PlatformTransactionManager txManager,
            @Value("${pixie.core.base-url:http://127.0.0.1:8080}") String pixieCoreUrl,
            @Value("${pixie.integration.api-key:pixie-lineflow-dev-key-change-me}") String integrationApiKey,
            @Value("${saas.auth.admin-username:admin}") String adminUser,
            @Value("${saas.auth.admin-password:admin123}") String adminPass
    ) {
        this.jdbc = jdbc;
        this.matchingClient = matchingClient;
        this.txTemplate = txManager != null ? new TransactionTemplate(txManager) : null;
        this.pixieCoreUrl = pixieCoreUrl.replaceAll("/+$", "");
        this.integrationApiKey = integrationApiKey == null ? "" : integrationApiKey.trim();
        this.adminUser = adminUser;
        this.adminPass = adminPass;
    }

    @PreDestroy
    void shutdownHttp() {
        try {
            http.close();
        } catch (Exception ignored) {}
    }

    private void runInTx(Runnable action) {
        if (txTemplate != null) {
            txTemplate.executeWithoutResult(st -> action.run());
        } else {
            action.run();
        }
    }

    public record WorkspaceCtx(
            long workspaceId,
            long companyId,
            String name,
            String city,
            String tariffCode,
            TariffCatalog.TariffPlan plan,
            int totalCompetitorsLimit,
            int extraCompetitorsSlots,
            int extraRecipientsSlots,
            boolean onboardingCompleted,
            String status,
            Instant paidUntil,
            boolean autoRenew
    ) {}

    public WorkspaceCtx loadWorkspace(long workspaceId) {
        List<WorkspaceCtx> list = jdbc.query("""
                SELECT id, company_id, name, COALESCE(city, 'краснодар') AS city,
                       COALESCE(tariff_code, 'rhythm') AS tariff_code,
                       COALESCE(extra_competitors_slots, 0) AS extra_comp,
                       COALESCE(extra_recipients_slots, 0) AS extra_rec,
                       COALESCE(onboarding_completed, true) AS onb,
                       COALESCE(status, 'ACTIVE') AS status,
                       paid_until,
                       COALESCE(auto_renew, true) AS auto_renew
                FROM saas.workspaces
                WHERE id = ?
                """, (rs, i) -> {
            TariffCatalog.TariffPlan plan = TariffCatalog.resolve(rs.getString("tariff_code"));
            int extraComp = rs.getInt("extra_comp");
            Timestamp pu = rs.getTimestamp("paid_until");
            return new WorkspaceCtx(
                    rs.getLong("id"),
                    rs.getLong("company_id"),
                    rs.getString("name"),
                    rs.getString("city"),
                    plan.code(),
                    plan,
                    plan.competitorsLimit() + extraComp,
                    extraComp,
                    rs.getInt("extra_rec"),
                    rs.getBoolean("onb"),
                    rs.getString("status"),
                    pu == null ? Instant.now().plusSeconds(30L * 86400) : pu.toInstant(),
                    rs.getBoolean("auto_renew")
            );
        }, workspaceId);
        if (list.isEmpty()) {
            throw new IllegalArgumentException("Рабочее пространство не найдено");
        }
        return list.get(0);
    }

    public List<Long> loadTrackedCompetitorIds(long workspaceId, long ownCompanyId, int limit) {
        return jdbc.query("""
                SELECT company_id
                FROM saas.tracked_salons
                WHERE workspace_id = ? AND is_active = TRUE AND role = 'COMPETITOR' AND company_id <> ?
                ORDER BY sort_order ASC, id ASC
                LIMIT ?
                """, (rs, i) -> rs.getLong("company_id"), workspaceId, ownCompanyId, limit);
    }

    // =========================================================================
    // 1. Dashboard Summary (Сводка дня)
    // =========================================================================
    public Map<String, Object> getSummary(long workspaceId) {
        return cached(workspaceId, "summary", () -> computeSummary(workspaceId));
    }

    private Map<String, Object> computeSummary(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        List<Long> compIds = loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), ws.totalCompetitorsLimit());
        List<Long> allIds = new ArrayList<>();
        allIds.add(ws.companyId());
        allIds.addAll(compIds);

        Map<Long, Map<String, Object>> profiles = loadCompanyProfiles(allIds);
        LocalDate snapshotCutoff = computePlanSnapshotDate(ws.plan());
        Map<Long, Double> pastLoad7d = loadPastAvgLoad(allIds, Math.max(7, ws.plan().historyDays()), snapshotCutoff);
        List<Map<String, Object>> sevenDayMatrix = loadSevenDayMatrix(ws.companyId(), allIds, profiles, ws.plan().forecastDays(), snapshotCutoff);
        Map<String, Object> pricing = getPricing(workspaceId);
        Map<String, Object> bookingFlags = loadBookingStatusForCompany(ws.companyId());
        Map<String, Object> myProfile = profiles.getOrDefault(ws.companyId(), Map.of());

        // Compute KPIs
        Double myLoad7d = pastLoad7d.get(ws.companyId());
        double compLoadAvg = compIds.stream()
                .map(pastLoad7d::get).filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue).average().orElse(-1);

        // Next N days average load + tomorrow details from matrix
        Integer myNext7d = null;
        int compNextSum = 0, compNextCnt = 0;
        String myTomorrowLabel = "нет данных";
        Integer myTomorrowFreeSlots = null;
        Integer myTomorrowLoadPct = null;
        boolean myTomorrowDayOff = false;
        for (var row : sevenDayMatrix) {
            boolean isTarget = Boolean.TRUE.equals(row.get("isTarget"));
            Integer avgL = (Integer) row.get("avgLoadPct");
            if (isTarget) {
                myNext7d = avgL;
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> days = (List<Map<String, Object>>) row.get("days");
                if (days != null && days.size() > 1) {
                    Map<String, Object> tm = days.get(1);
                    myTomorrowLabel = String.valueOf(tm.get("label"));
                    myTomorrowFreeSlots = (Integer) tm.get("freeSlots");
                    myTomorrowLoadPct = (Integer) tm.get("loadPct");
                    myTomorrowDayOff = Boolean.TRUE.equals(tm.get("dayOff"));
                }
            } else if (avgL != null) {
                compNextSum += avgL;
                compNextCnt++;
            }
        }
        Integer compNext7d = compNextCnt > 0 ? Math.round((float) compNextSum / compNextCnt) : null;

        int[] widgetGaps = loadMyWidgetGaps(ws.companyId());
        Map<String, Object> revGap = computeReviewsGapUpward(ws.companyId(), compIds, profiles);
        List<Map<String, Object>> events = loadRecentEvents(compIds, profiles);
        Integer unansweredReviews = jdbc.queryForObject("""
                SELECT COUNT(*) FROM collect.map_reviews
                WHERE company_id = ? AND (reply_text IS NULL OR TRIM(reply_text) = '')
                """, Integer.class, ws.companyId());
        int unansweredCnt = unansweredReviews == null ? 0 : unansweredReviews;

        Integer priceDiffPct = pricing.get("avgDiffPct") instanceof Number n ? n.intValue() : null;

        // Top review competitor (name + count)
        String topRevCompName = null;
        int topRevCompCount = 0;
        for (long cid : compIds) {
            Map<String, Object> cp = profiles.get(cid);
            if (cp == null) continue;
            int totalRev = Math.max(intOr(cp.get("yandexReviews"), 0), intOr(cp.get("twoGisReviews"), 0));
            if (totalRev > topRevCompCount) {
                topRevCompCount = totalRev;
                topRevCompName = String.valueOf(cp.get("name"));
            }
        }

        // Chart quick day hint: your best free-slot days + competitors' busiest day
        String chartDayHint = buildChartDayHint(sevenDayMatrix);

        // Competitor names list for "Сравнение с N салонами"
        List<String> competitorNames = compIds.stream()
                .map(cid -> String.valueOf(profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid)))
                .toList();

        // Human BLUF summary (Facts + Actionable "Что это значит")
        StringBuilder facts = new StringBuilder();
        if (myNext7d != null && compNext7d != null) {
            facts.append(String.format("Загрузка на %d дней вперёд — %d%% (у %d салонов рядом в среднем — %d%%). ",
                    ws.plan().forecastDays(), myNext7d, compIds.size(), compNext7d));
        } else if (myLoad7d != null && compLoadAvg >= 0) {
            facts.append(String.format("За прошлую неделю загрузка — %d%% (у салонов рядом в среднем — %d%%). ",
                    Math.round(myLoad7d), Math.round(compLoadAvg)));
        }
        if (myTomorrowDayOff) {
            facts.append("Завтра у вас выходной. ");
        } else if (myTomorrowLoadPct != null && myTomorrowFreeSlots != null) {
            facts.append(myTomorrowFreeSlots == 0
                    ? "Завтра все окна заняты (100%). "
                    : String.format("Завтра загрузка %d%%, свободно %s. ", myTomorrowLoadPct, formatSlotsRu(myTomorrowFreeSlots)));
        }
        if (priceDiffPct != null && Math.abs(priceDiffPct) >= 5) {
            facts.append(priceDiffPct < 0
                    ? String.format("Цены ниже конкурентов на %d%% по совпадающим услугам.", Math.abs(priceDiffPct))
                    : String.format("Цены выше конкурентов на %d%% по совпадающим услугам.", priceDiffPct));
        } else {
            facts.append("Цены на уровне среднего по совпадающим услугам.");
        }

        List<String> actionBullets = new ArrayList<>();
        if (myNext7d != null && myNext7d < 50 && myTomorrowLoadPct != null && myTomorrowLoadPct >= 70) {
            actionBullets.add("Ближайший день почти закрыт, а дальше много свободных окон — самое время предложить запись постоянным клиентам.");
        } else if (myNext7d != null && myNext7d < 45) {
            actionBullets.add("На ближайшие дни остаётся много свободных окон — проверьте, видна ли онлайн-запись на картах, и напомните о себе базе.");
        } else if (myNext7d != null && myNext7d >= 75) {
            actionBullets.add("Запись на ближайшие дни плотная — хороший момент пересмотреть цены на самые востребованные услуги.");
        }
        if (priceDiffPct != null && priceDiffPct <= -10) {
            actionBullets.add(String.format("Цены ниже конкурентов на %d%% — повод проверить прайс и начать с услуг, где разница больше всего.", Math.abs(priceDiffPct)));
        }
        if (unansweredCnt > 0) {
            actionBullets.add(String.format("Без ответа %d отзыв%s — начните с последних, клиенты читают ответы салона.",
                    unansweredCnt, unansweredCnt % 10 == 1 && unansweredCnt % 100 != 11 ? "" : (unansweredCnt % 10 >= 2 && unansweredCnt % 10 <= 4 && (unansweredCnt % 100 < 12 || unansweredCnt % 100 > 14) ? "а" : "ов")));
        }
        int myMaxRev = Math.max(intOr(myProfile.get("yandexReviews"), 0), intOr(myProfile.get("twoGisReviews"), 0));
        if (topRevCompName != null && topRevCompCount > myMaxRev + 10) {
            actionBullets.add(String.format("У «%s» %d отзывов, у вас %d — разрыв можно постепенно сокращать.", topRevCompName, topRevCompCount, myMaxRev));
        }
        if (widgetGaps[0] > 0) {
            actionBullets.add(String.format("У %d мастер%s нет фото в онлайн-записи — добавьте фото, клиенты чаще выбирают по фото.",
                    widgetGaps[0], widgetGaps[0] == 1 ? "а" : "ов"));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("workspace", workspaceToMap(ws));
        out.put("salon", myProfile);
        out.put("pixieSummary", facts.toString().trim());
        out.put("pixieActions", actionBullets.stream().limit(3).toList());
        out.put("competitorNames", competitorNames);
        out.put("chartDayHint", chartDayHint);
        out.put("kpis", mapOf(
                "myPastLoad7d", myLoad7d == null ? null : Math.round(myLoad7d),
                "compPastLoad7d", compLoadAvg < 0 ? null : Math.round(compLoadAvg),
                "myNextLoad7d", myNext7d,
                "compNextLoad7d", compNext7d,
                "myTomorrow", myTomorrowLabel,
                "myTomorrowFreeSlots", myTomorrowFreeSlots,
                "myTomorrowLoadPct", myTomorrowLoadPct,
                "myTomorrowDayOff", myTomorrowDayOff,
                "priceLevel", pricing.get("priceLevelLabel"),
                "priceLevelNote", pricing.get("priceLevelNote"),
                "priceDiffPct", priceDiffPct,
                "yandexRating", myProfile.get("yandexRating"),
                "yandexReviews", myProfile.get("yandexReviews"),
                "twoGisRating", myProfile.get("twoGisRating"),
                "twoGisReviews", myProfile.get("twoGisReviews"),
                "reviewsGap", revGap,
                "topReviewCompetitorName", topRevCompName,
                "topReviewCompetitorCount", topRevCompCount,
                "unansweredReviewsCount", unansweredCnt,
                "bookingYandex", bookingFlags.get("yandex"),
                "booking2gis", bookingFlags.get("twoGis"),
                "bookingHuman", bookingFlags.get("human"),
                "mastersWithoutPhoto", widgetGaps[0],
                "mastersZeroSlots3d", widgetGaps[1],
                "trackedCompetitorsCount", compIds.size(),
                "trackedCompetitorsLimit", ws.totalCompetitorsLimit()
        ));
        out.put("loadChartSeries", sevenDayMatrix);
        out.put("recentEvents", events);
        return out;
    }

    private String buildChartDayHint(List<Map<String, Object>> series) {
        if (series == null || series.isEmpty()) return "";
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> myDays = (List<Map<String, Object>>) series.get(0).get("days");
        if (myDays == null || myDays.isEmpty()) return "";

        // Find up to 2 days with most free slots for own salon
        List<Map<String, Object>> myWorkDays = myDays.stream()
                .filter(d -> !Boolean.TRUE.equals(d.get("dayOff")) && d.get("freeSlots") instanceof Integer f && f > 0)
                .sorted((a, b) -> Integer.compare((Integer) b.get("freeSlots"), (Integer) a.get("freeSlots")))
                .limit(2)
                .toList();

        // Find busiest day across competitors
        String busiestCompDay = null;
        double bestCompAvg = -1;
        for (int i = 0; i < myDays.size(); i++) {
            int sum = 0, cnt = 0;
            for (int r = 1; r < series.size(); r++) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> cd = (List<Map<String, Object>>) series.get(r).get("days");
                if (cd != null && i < cd.size() && !Boolean.TRUE.equals(cd.get(i).get("dayOff")) && cd.get(i).get("loadPct") instanceof Integer lp) {
                    sum += lp;
                    cnt++;
                }
            }
            if (cnt > 0) {
                double avg = (double) sum / cnt;
                if (avg > bestCompAvg) {
                    bestCompAvg = avg;
                    busiestCompDay = String.valueOf(myDays.get(i).get("dateLabel"));
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        if (!myWorkDays.isEmpty()) {
            String myFreeStr = myWorkDays.stream().map(d -> String.valueOf(d.get("dateLabel"))).reduce((a, b) -> a + " и " + b).orElse("");
            sb.append("У вашего салона больше всего свободных окон — ").append(myFreeStr).append(".");
        }
        if (busiestCompDay != null && bestCompAvg >= 40) {
            if (!sb.isEmpty()) sb.append(" ");
            sb.append("У салонов рядом плотнее всего — ").append(busiestCompDay).append(" (в среднем ").append(Math.round(bestCompAvg)).append("%).");
        }
        return sb.toString();
    }

    // =========================================================================
    // 2. Load Matrix (Загрузка салонов)
    // =========================================================================
    public Map<String, Object> getLoadMatrix(long workspaceId) {
        return cached(workspaceId, "load", () -> computeLoadMatrix(workspaceId));
    }

    private Map<String, Object> computeLoadMatrix(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        List<Long> compIds = loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), ws.totalCompetitorsLimit());
        List<Long> allIds = new ArrayList<>();
        allIds.add(ws.companyId());
        allIds.addAll(compIds);

        LocalDate snapshotCutoff = computePlanSnapshotDate(ws.plan());
        int histDays = Math.max(7, ws.plan().historyDays());
        LocalDate histFrom = snapshotCutoff.minusDays(histDays);
        String pastPeriodLabel = "за " + histFrom.format(DD_MM) + "–" + snapshotCutoff.format(DD_MM);

        Map<Long, Map<String, Object>> profiles = loadCompanyProfiles(allIds);
        List<Map<String, Object>> matrix = loadSevenDayMatrix(ws.companyId(), allIds, profiles, ws.plan().forecastDays(), snapshotCutoff);
        Map<Long, Double> past7d = loadPastAvgLoad(allIds, histDays, snapshotCutoff);

        for (var row : matrix) {
            long cid = ((Number) row.get("companyId")).longValue();
            Double p7 = past7d.get(cid);
            row.put("past7dLoadPct", p7 == null ? null : Math.round(p7));
        }

        // Opportunity highlight with REAL competitor names instead of "у 2 конкурентов"
        List<String> opportunities = new ArrayList<>();
        if (!matrix.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> myDays = (List<Map<String, Object>>) matrix.get(0).get("days");
            if (myDays != null) {
                for (int d = 0; d < myDays.size(); d++) {
                    Map<String, Object> md = myDays.get(d);
                    boolean myDayOff = Boolean.TRUE.equals(md.get("dayOff"));
                    Integer myFree = (Integer) md.get("freeSlots");
                    if (myDayOff || myFree == null || myFree < 3) continue;
                    List<String> fullNames = new ArrayList<>();
                    for (int r = 1; r < matrix.size(); r++) {
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> cdList = (List<Map<String, Object>>) matrix.get(r).get("days");
                        if (cdList != null && d < cdList.size()) {
                            Map<String, Object> cd = cdList.get(d);
                            if (Boolean.TRUE.equals(cd.get("fullyBooked"))) {
                                fullNames.add(String.valueOf(matrix.get(r).get("name")));
                            }
                        }
                    }
                    if (!fullNames.isEmpty()) {
                        String namesStr = fullNames.size() <= 3
                                ? String.join(", ", fullNames)
                                : String.join(", ", fullNames.subList(0, 3)) + " и ещё " + (fullNames.size() - 3);
                        opportunities.add(String.format("%s — мест нет: %s. У вас свободно %s — хороший день напомнить о записи своей базе.",
                                md.get("dateLabel"), namesStr, formatSlotsRu(myFree)));
                    }
                }
            }
        }

        return mapOf(
                "matrix", matrix,
                "opportunities", opportunities,
                "pastPeriodLabel", pastPeriodLabel,
                "planCapabilities", buildPlanCapabilities(ws.plan()),
                "methodologyNote", "Загрузка считается по свободным окнам в открытой записи: берём утренние данные за 14 дней. Выходные без смены показываем отдельно."
        );
    }

    // =========================================================================
    // 3. Competitors Management (Конкуренты без карты + умный поиск по городу)
    // =========================================================================
    public Map<String, Object> getCompetitors(long workspaceId) {
        return cached(workspaceId, "competitors", () -> computeCompetitors(workspaceId));
    }

    private Map<String, Object> computeCompetitors(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        List<Long> compIds = loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), ws.totalCompetitorsLimit());
        List<Long> allIds = new ArrayList<>();
        allIds.add(ws.companyId());
        allIds.addAll(compIds);

        Map<Long, Map<String, Object>> profiles = loadCompanyProfiles(allIds);
        Map<Long, Double> past7d = loadPastAvgLoad(allIds, Math.max(7, ws.plan().historyDays()), computePlanSnapshotDate(ws.plan()));
        Map<Long, Integer> rev90d = loadReviews90d(allIds);
        Map<Long, Integer> mastersCnt = loadMastersCount(allIds);
        Map<Long, Map<String, Object>> bookingMap = loadBookingStatusBatch(allIds);

        // Distances from saas.tracked_salons
        Map<Long, Integer> distMap = new HashMap<>();
        jdbc.query("SELECT company_id, COALESCE(distance_m, 0) AS dm FROM saas.tracked_salons WHERE workspace_id = ?",
                rs -> { distMap.put(rs.getLong("company_id"), rs.getInt("dm")); }, workspaceId);

        Map<String, Object> myProf = profiles.getOrDefault(ws.companyId(), Map.of());
        Double myLat = myProf.get("latitude") instanceof Number n ? n.doubleValue() : null;
        Double myLon = myProf.get("longitude") instanceof Number n ? n.doubleValue() : null;

        List<Map<String, Object>> items = new ArrayList<>();
        int withBookingBoth = 0;
        String topLoadName = null;
        long topLoadVal = -1;
        String topRevName = null;
        int topRevVal = -1;
        for (long cid : compIds) {
            Map<String, Object> p = new LinkedHashMap<>(profiles.getOrDefault(cid, Map.of()));
            int dm = distMap.getOrDefault(cid, 0);
            String distHuman;
            if (dm > 0) {
                distHuman = formatDistM(dm);
            } else {
                Double cLat = p.get("latitude") instanceof Number n ? n.doubleValue() : null;
                Double cLon = p.get("longitude") instanceof Number n ? n.doubleValue() : null;
                Integer hv = haversineMeters(myLat, myLon, cLat, cLon);
                distHuman = hv != null && hv > 0 ? "≈ " + formatDistM(hv) : "—";
            }
            p.put("distanceHuman", distHuman);
            Double l7 = past7d.get(cid);
            Long l7Rnd = l7 == null ? null : Math.round(l7);
            p.put("past7dLoadPct", l7Rnd);
            int r90 = rev90d.getOrDefault(cid, 0);
            p.put("reviews90d", r90);
            int mCnt = mastersCnt.getOrDefault(cid, 0);
            p.put("mastersCount", mCnt);
            p.put("activeMasters", mCnt);
            Map<String, Object> bk = bookingMap.getOrDefault(cid, Map.of("yandex", false, "twoGis", false, "human", "нет на картах"));
            boolean bkYa = Boolean.TRUE.equals(bk.get("yandex"));
            boolean bk2g = Boolean.TRUE.equals(bk.get("twoGis"));
            p.put("bookingYandex", bkYa);
            p.put("booking2gis", bk2g);
            p.put("bookingHuman", bk.get("human"));
            if (bkYa && bk2g) withBookingBoth++;
            if (l7Rnd != null && l7Rnd > topLoadVal) {
                topLoadVal = l7Rnd;
                topLoadName = String.valueOf(p.getOrDefault("name", ""));
            }
            if (r90 > topRevVal) {
                topRevVal = r90;
                topRevName = String.valueOf(p.getOrDefault("name", ""));
            }
            items.add(p);
        }

        String summaryConclusion;
        if (items.isEmpty()) {
            summaryConclusion = "Добавьте до " + ws.totalCompetitorsLimit() + " ближайших салонов, чтобы Пикси сравнивала цены, загрузку и отзывы.";
        } else {
            List<String> parts = new ArrayList<>();
            if (topLoadName != null && !topLoadName.isBlank()) {
                parts.add("Самая высокая загрузка за прошлую неделю — у «" + topLoadName + "» (" + topLoadVal + "%)");
            }
            if (topRevName != null && topRevVal > 0) {
                parts.add("больше всего новых отзывов за 90 дней у «" + topRevName + "» (" + topRevVal + ")");
            }
            parts.add("онлайн-запись на обеих картах есть у " + withBookingBoth + " из " + items.size() + " конкурентов");
            summaryConclusion = String.join(", ", parts) + ".";
        }

        // Recommended candidates from graph (up to 15 excluding already tracked)
        Set<Long> trackedSet = new HashSet<>(allIds);
        List<Map<String, Object>> recommended = jdbc.query("""
                SELECT c.id, c.name, c.city, c.address, c.yandex_rating, c.two_gis_rating,
                       l.distance_km, l.service_overlap_pct
                FROM collect.salon_competitor_edges l
                JOIN app.platform_companies c ON c.id = l.target_company_id
                WHERE l.source_company_id = ? AND c.is_active = TRUE
                ORDER BY l.service_overlap_pct DESC NULLS LAST,
                         l.shared_codes_count DESC NULLS LAST,
                         l.distance_km ASC NULLS LAST,
                         l.rank_order ASC,
                         l.target_company_id ASC
                LIMIT 20
                """, (rs, i) -> {
            long tid = rs.getLong("id");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("companyId", tid);
            m.put("name", rs.getString("name"));
            m.put("address", formatAddressRu(rs.getString("city"), rs.getString("address")));
            m.put("yandexRating", rs.getObject("yandex_rating"));
            m.put("twoGisRating", rs.getObject("two_gis_rating"));
            Double dkm = getNullableDouble(rs, "distance_km");
            m.put("distanceHuman", dkm == null ? "—" : formatDistM((int) Math.round(dkm * 1000)));
            m.put("alreadyTracked", trackedSet.contains(tid));
            return m;
        }, ws.companyId());

        return mapOf(
                "competitors", items,
                "recommended", recommended,
                "limit", ws.totalCompetitorsLimit(),
                "used", items.size(),
                "canAddMore", items.size() < ws.totalCompetitorsLimit(),
                "summaryConclusion", summaryConclusion
        );
    }

    public List<Map<String, Object>> searchCompetitorsInCity(long workspaceId, String query) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        String q = query == null ? "" : query.trim();
        if (q.length() < 2) return List.of();

        String dominantCluster = detectDominantCluster(ws.companyId());
        Set<Long> already = new HashSet<>(loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), 50));
        already.add(ws.companyId());

        String like = "%" + escapeLike(q.toLowerCase(Locale.ROOT)) + "%";
        List<Map<String, Object>> rows;
        if (dominantCluster != null) {
            rows = jdbc.query("""
                    SELECT c.id, c.name, c.address, c.yandex_rating, c.two_gis_rating
                    FROM app.platform_companies c
                    WHERE LOWER(TRIM(c.city)) = LOWER(TRIM(?))
                      AND c.is_active = TRUE
                      AND c.id <> ?
                      AND (LOWER(c.name) LIKE ? ESCAPE '\\' OR LOWER(COALESCE(c.address, '')) LIKE ? ESCAPE '\\')
                      AND EXISTS (
                          SELECT 1 FROM collect.salon_services s
                          WHERE s.company_id = c.id AND s.is_active = TRUE AND s.cluster_code = ?
                      )
                    ORDER BY COALESCE(c.yandex_review_count, 0) + COALESCE(c.two_gis_review_count, 0) DESC
                    LIMIT 15
                    """, (rs, i) -> {
                long id = rs.getLong("id");
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("companyId", id);
                m.put("name", rs.getString("name"));
                m.put("address", formatAddressRu(ws.city(), rs.getString("address")));
                m.put("yandexRating", rs.getObject("yandex_rating"));
                m.put("twoGisRating", rs.getObject("two_gis_rating"));
                m.put("alreadyTracked", already.contains(id));
                return m;
            }, ws.city(), ws.companyId(), like, like, dominantCluster);
        } else {
            rows = jdbc.query("""
                    SELECT c.id, c.name, c.address, c.yandex_rating, c.two_gis_rating
                    FROM app.platform_companies c
                    WHERE LOWER(TRIM(c.city)) = LOWER(TRIM(?))
                      AND c.is_active = TRUE
                      AND c.id <> ?
                      AND (LOWER(c.name) LIKE ? ESCAPE '\\' OR LOWER(COALESCE(c.address, '')) LIKE ? ESCAPE '\\')
                    ORDER BY COALESCE(c.yandex_review_count, 0) + COALESCE(c.two_gis_review_count, 0) DESC
                    LIMIT 15
                    """, (rs, i) -> {
                long id = rs.getLong("id");
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("companyId", id);
                m.put("name", rs.getString("name"));
                m.put("address", formatAddressRu(ws.city(), rs.getString("address")));
                m.put("yandexRating", rs.getObject("yandex_rating"));
                m.put("twoGisRating", rs.getObject("two_gis_rating"));
                m.put("alreadyTracked", already.contains(id));
                return m;
            }, ws.city(), ws.companyId(), like, like);
        }
        return rows;
    }

    public Map<String, Object> replaceCompetitor(long workspaceId, long oldCompanyId, long newCompanyId) {
        runInTx(() -> {
            jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
            WorkspaceCtx ws = loadWorkspace(workspaceId);
            if (newCompanyId == ws.companyId()) {
                throw new IllegalArgumentException("Нельзя добавить собственный салон в список конкурентов");
            }
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM app.platform_companies WHERE id = ? AND is_active = TRUE",
                    Integer.class, newCompanyId);
            if (exists == null || exists == 0) {
                throw new IllegalArgumentException("Выбранный салон не найден в базе");
            }
            int deleted = jdbc.update("""
                    DELETE FROM saas.tracked_salons
                    WHERE workspace_id = ? AND company_id = ? AND role = 'COMPETITOR'
                    """, workspaceId, oldCompanyId);
            if (deleted == 0) {
                throw new IllegalArgumentException("Заменяемый конкурент не найден в вашем списке");
            }
            int distM = lookupDistanceM(ws.companyId(), newCompanyId);
            jdbc.update("""
                    INSERT INTO saas.tracked_salons (workspace_id, company_id, role, distance_m, sort_order, source, is_active)
                    VALUES (?, ?, 'COMPETITOR', ?, 50, 'MANUAL', true)
                    ON CONFLICT (workspace_id, company_id) DO UPDATE SET is_active = true, source = 'MANUAL', distance_m = EXCLUDED.distance_m
                    """, workspaceId, newCompanyId, distM);
            markRematchNeededInTx(workspaceId);
        });
        if (matchingClient != null) {
            matchingClient.requestRematch(workspaceId, false);
        }
        evictWorkspace(workspaceId);
        return getCompetitors(workspaceId);
    }

    public Map<String, Object> addCompetitor(long workspaceId, long newCompanyId) {
        boolean[] changed = {false};
        runInTx(() -> {
            jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
            WorkspaceCtx ws = loadWorkspace(workspaceId);
            if (newCompanyId == ws.companyId()) {
                throw new IllegalArgumentException("Нельзя добавить собственный салон в список конкурентов");
            }
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM app.platform_companies WHERE id = ? AND is_active = TRUE",
                    Integer.class, newCompanyId);
            if (exists == null || exists == 0) {
                throw new IllegalArgumentException("Выбранный салон не найден в базе");
            }
            List<Long> current = loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), 100);
            if (current.contains(newCompanyId)) {
                return;
            }
            if (current.size() >= ws.totalCompetitorsLimit()) {
                throw new IllegalArgumentException("Достигнут лимит тарифа (" + ws.totalCompetitorsLimit() + " конкурентов). Замените одного из списка или добавьте слот «+1 конкурент».");
            }
            int distM = lookupDistanceM(ws.companyId(), newCompanyId);
            jdbc.update("""
                    INSERT INTO saas.tracked_salons (workspace_id, company_id, role, distance_m, sort_order, source, is_active)
                    VALUES (?, ?, 'COMPETITOR', ?, ?, 'MANUAL', true)
                    ON CONFLICT (workspace_id, company_id) DO UPDATE SET is_active = true, source = 'MANUAL'
                    """, workspaceId, newCompanyId, distM, current.size() + 1);
            markRematchNeededInTx(workspaceId);
            changed[0] = true;
        });
        if (changed[0] && matchingClient != null) {
            matchingClient.requestRematch(workspaceId, false);
        }
        evictWorkspace(workspaceId);
        return getCompetitors(workspaceId);
    }

    public Map<String, Object> removeCompetitor(long workspaceId, long companyIdToRemove) {
        runInTx(() -> {
            jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
            jdbc.update("DELETE FROM saas.tracked_salons WHERE workspace_id = ? AND company_id = ? AND role = 'COMPETITOR'",
                    workspaceId, companyIdToRemove);
            markRematchNeededInTx(workspaceId);
        });
        if (matchingClient != null) {
            matchingClient.requestRematch(workspaceId, false);
        }
        evictWorkspace(workspaceId);
        return getCompetitors(workspaceId);
    }

    // =========================================================================
    // 4. Pricing & Services (Прайс и услуги — конкретные услуги и пары)
    // =========================================================================
    private static final String SVC_ROW_PREFIX = "SVC:";

    public Map<String, Object> getPricing(long workspaceId) {
        return cached(workspaceId, "pricing", () -> computePricing(workspaceId));
    }

    private Map<String, Object> computePricing(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        List<Long> compIds = loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), ws.totalCompetitorsLimit());
        List<Long> allIds = new ArrayList<>();
        allIds.add(ws.companyId());
        allIds.addAll(compIds);
        Map<Long, Map<String, Object>> profiles = loadCompanyProfiles(allIds);

        List<Map<String, Object>> competitors = new ArrayList<>();
        for (long cid : compIds) {
            competitors.add(mapOf(
                    "companyId", cid,
                    "name", profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid)
            ));
        }

        TaxonomySnapshot tax = loadServiceTaxonomy();
        Map<String, String> codeTitle = tax.titles();
        Map<String, String> codeCluster = tax.clusters();

        String in = String.join(",", Collections.nCopies(allIds.size(), "?"));
        record RawSvc(long id, long companyId, String name, String category, String canonicalCode, String clusterCode, Double priceMin, Double priceMax) {
            double midPrice() {
                if (priceMin != null && priceMin > 0 && priceMax != null && priceMax > priceMin) {
                    return (priceMin + priceMax) / 2.0;
                }
                if (priceMin != null && priceMin > 0) return priceMin;
                return priceMax != null && priceMax > 0 ? priceMax : 0.0;
            }
            String priceLabel() {
                long lo = priceMin == null ? 0 : Math.round(priceMin);
                long hi = priceMax == null ? 0 : Math.round(priceMax);
                if (lo > 0 && hi > lo) return String.format("%,d–%,d ₽", lo, hi).replace(',', ' ');
                long v = lo > 0 ? lo : hi;
                return v > 0 ? String.format("%,d ₽", v).replace(',', ' ') : "—";
            }
        }

        Map<Long, RawSvc> svcById = new HashMap<>();
        List<RawSvc> ownSvcs = new ArrayList<>();
        Map<Long, List<RawSvc>> compSvcsMap = new LinkedHashMap<>();
        for (long cid : compIds) compSvcsMap.put(cid, new ArrayList<>());

        Map<Long, Map<String, List<Double>>> canonicalPrices = new HashMap<>();
        Set<String> rawMyCodes = new HashSet<>();
        Set<String> myClusters = new HashSet<>();

        jdbc.query("""
                SELECT id, company_id, name, COALESCE(category_name, '') AS cat, canonical_code, cluster_code,
                       price_min, price_max
                FROM collect.salon_services
                WHERE company_id IN (""" + in + """
                ) AND is_active = TRUE
                ORDER BY COALESCE(display_order, 9999) ASC, id ASC
                """, rs -> {
            long sid = rs.getLong("id");
            long cid = rs.getLong("company_id");
            String cc = rs.getString("canonical_code");
            String cl = rs.getString("cluster_code");
            Double pMin = getNullableDouble(rs, "price_min");
            Double pMax = getNullableDouble(rs, "price_max");
            RawSvc rec = new RawSvc(sid, cid, rs.getString("name"), rs.getString("cat"), cc, cl, pMin, pMax);
            svcById.put(sid, rec);
            double mid = rec.midPrice();
            if (cid == ws.companyId()) {
                if (cc != null) rawMyCodes.add(cc);
                if (cl != null && !"OTHER".equals(cl)) myClusters.add(cl);
                if (mid > 0) ownSvcs.add(rec);
            } else if (compSvcsMap.containsKey(cid) && mid > 0) {
                compSvcsMap.get(cid).add(rec);
            }
            if (cc != null && !"OTHER".equals(cl) && mid >= 150) {
                canonicalPrices.computeIfAbsent(cid, k -> new HashMap<>())
                        .computeIfAbsent(cc, k -> new ArrayList<>()).add(mid);
            }
        }, allIds.toArray());

        // Ensure PixieCore (Single Matching Authority) has materialized AUTO pairs & ranks for current competitors
        boolean matchingPending = !ensureWorkspaceMatchesFresh(workspaceId, compIds);

        // Load user-managed service rows (own_service_id or SVC:<ownServiceId> in saas.tracked_services)
        List<Long> savedOwnIds = new ArrayList<>();
        if (supportsOwnServiceId()) {
            jdbc.query("""
                    SELECT canonical_code, own_service_id FROM saas.tracked_services
                    WHERE workspace_id = ? AND is_active = TRUE
                      AND (own_service_id IS NOT NULL OR canonical_code LIKE 'SVC:%')
                    ORDER BY sort_order ASC, id ASC
                    """, rs -> {
                long ownId = rs.getLong("own_service_id");
                if (!rs.wasNull() && ownId > 0) {
                    if (!savedOwnIds.contains(ownId)) savedOwnIds.add(ownId);
                    return;
                }
                String c = rs.getString("canonical_code");
                if (c != null && c.startsWith(SVC_ROW_PREFIX)) {
                    try {
                        long sid = Long.parseLong(c.substring(SVC_ROW_PREFIX.length()));
                        if (!savedOwnIds.contains(sid)) savedOwnIds.add(sid);
                    } catch (NumberFormatException ignored) {}
                }
            }, workspaceId);
        } else {
            jdbc.query("""
                    SELECT canonical_code FROM saas.tracked_services
                    WHERE workspace_id = ? AND is_active = TRUE AND canonical_code LIKE 'SVC:%'
                    ORDER BY sort_order ASC, id ASC
                    """, rs -> {
                String c = rs.getString("canonical_code");
                try {
                    long sid = Long.parseLong(c.substring(SVC_ROW_PREFIX.length()));
                    if (!savedOwnIds.contains(sid)) savedOwnIds.add(sid);
                } catch (NumberFormatException ignored) {}
            }, workspaceId);
        }

        // Load ALL unified matches (MANUAL, EXCLUDED, AUTO) materialized in saas.anchor_pairs
        Map<Long, Map<Long, StoredMatch>> allMatches = loadAllAnchorPairs(workspaceId);
        // Only fall back to MANUAL anchor_pairs when tracked_services is completely empty (legacy migration).
        // When tracked_services has active rows, it is the sole authority across MiniApp, PixieApp, and PDF.
        if (savedOwnIds.isEmpty()) {
            for (var e : allMatches.entrySet()) {
                boolean hasManualPair = e.getValue().values().stream()
                        .anyMatch(m -> "MANUAL".equals(m.source()) && m.compServiceId() != null);
                if (hasManualPair && !savedOwnIds.contains(e.getKey())) {
                    savedOwnIds.add(e.getKey());
                }
            }
        }

        int limit = ws.plan().servicesLimit();
        List<RawSvc> selectedRows = new ArrayList<>();
        if (!savedOwnIds.isEmpty()) {
            for (long sid : savedOwnIds) {
                RawSvc own = svcById.get(sid);
                if (own != null && own.companyId() == ws.companyId() && own.midPrice() > 0) {
                    selectedRows.add(own);
                }
                if (selectedRows.size() >= limit) break;
            }
        } else if (supportsV31Matching()) {
            // Read PixieCore's pre-ranked primary-grade recommended services directly from DB
            List<Long> rankedIds = jdbc.queryForList("""
                    SELECT own_service_id
                    FROM saas.workspace_service_ranks
                    WHERE workspace_id = ? AND is_primary_grade = TRUE
                    ORDER BY is_recommended DESC, rank_order ASC
                    LIMIT ?
                    """, Long.class, workspaceId, limit);
            for (long sid : rankedIds) {
                RawSvc svc = svcById.get(sid);
                if (svc != null && svc.companyId() == ws.companyId() && svc.midPrice() > 0) {
                    selectedRows.add(svc);
                }
            }
        }
        if (selectedRows.isEmpty() && savedOwnIds.isEmpty()) {
            // Graceful fallback if PixieCore was offline on very first workspace creation
            for (RawSvc own : ownSvcs) {
                selectedRows.add(own);
                if (selectedRows.size() >= limit) break;
            }
        }

        // Build comparison table rows strictly from persisted saas.anchor_pairs (zero local matching!)
        List<Map<String, Object>> comparisons = new ArrayList<>();
        List<Double> diffsPct = new ArrayList<>();
        Set<Long> addedIds = new HashSet<>();

        for (RawSvc own : selectedRows) {
            addedIds.add(own.id());
            Map<Long, StoredMatch> matchesForOwn = allMatches.getOrDefault(own.id(), Map.of());
            boolean rowHasManual = matchesForOwn.values().stream().anyMatch(m -> !"AUTO".equals(m.source()));
            List<Double> cVals = new ArrayList<>();
            List<Map<String, Object>> pairs = new ArrayList<>();

            for (long cid : compIds) {
                RawSvc matched = null;
                StoredMatch sm = matchesForOwn.get(cid);
                String cellMode = "NONE";
                if (sm != null) {
                    if ("EXCLUDED".equals(sm.source())) {
                        cellMode = "EXCLUDED";
                    } else if (sm.compServiceId() != null) {
                        matched = svcById.get(sm.compServiceId());
                        if (matched != null) {
                            cellMode = sm.source();
                        }
                    }
                }
                if (matched != null && matched.midPrice() > 0) {
                    cVals.add(matched.midPrice());
                }
                pairs.add(mapOf(
                        "compCompanyId", cid,
                        "compName", profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid),
                        "compServiceId", matched == null ? null : matched.id(),
                        "compServiceName", matched == null ? null : matched.name(),
                        "compPrice", matched == null ? null : Math.round(matched.midPrice()),
                        "compPriceLabel", matched == null ? "—" : matched.priceLabel(),
                        "matchMode", cellMode
                ));
            }

            long myRnd = Math.round(own.midPrice());
            Long avgRnd = cVals.isEmpty() ? null : Math.round(median(cVals));
            Long minP = cVals.isEmpty() ? null : Math.round(Collections.min(cVals));
            Long maxP = cVals.isEmpty() ? null : Math.round(Collections.max(cVals));
            Long diffRub = avgRnd == null ? null : (myRnd - avgRnd);
            Integer diffPct = (avgRnd != null && avgRnd > 0) ? (int) Math.round(diffRub * 100.0 / avgRnd) : null;
            if (diffPct != null) diffsPct.add((double) diffPct);

            comparisons.add(mapOf(
                    "ownServiceId", own.id(),
                    "title", own.name(),
                    "category", own.category(),
                    "myPrice", myRnd,
                    "myPriceLabel", own.priceLabel(),
                    "competitorsAvgPrice", avgRnd,
                    "diffRub", diffRub,
                    "diffPct", diffPct,
                    "fromPrice", minP,
                    "toPrice", maxP,
                    "compsCount", cVals.size(),
                    "matchMode", rowHasManual ? "MANUAL" : "AUTO",
                    "pairs", pairs
            ));
        }

        String priceLevelLabel = "Средний";
        String priceLevelNote = "Цены в целом на уровне среднего у конкурентов";
        Integer avgDiffPct = null;
        if (!diffsPct.isEmpty()) {
            double avgDiff = median(diffsPct);
            avgDiffPct = (int) Math.round(avgDiff);
            if (avgDiff <= -15) {
                priceLevelLabel = "Ниже рынка на " + Math.abs(avgDiffPct) + "%";
                priceLevelNote = "В среднем на " + Math.abs(avgDiffPct) + "% ниже, чем у отслеживаемых конкурентов";
            } else if (avgDiff <= -6) {
                priceLevelLabel = "Ниже конкурентов на " + Math.abs(avgDiffPct) + "%";
                priceLevelNote = "В среднем на " + Math.abs(avgDiffPct) + "% ниже, чем у отслеживаемых конкурентов";
            } else if (avgDiff >= 18) {
                priceLevelLabel = "Выше конкурентов на " + avgDiffPct + "%";
                priceLevelNote = "В среднем на " + avgDiffPct + "% выше, чем у отслеживаемых конкурентов";
            } else if (avgDiff >= 6) {
                priceLevelLabel = "Выше среднего на " + avgDiffPct + "%";
                priceLevelNote = "В среднем на " + avgDiffPct + "% выше, чем у отслеживаемых конкурентов";
            } else {
                priceLevelLabel = "На уровне конкурентов";
                priceLevelNote = "Близко к среднему уровню по " + diffsPct.size() + " сопоставленным услугам";
            }
        }

        // Top-3 biggest divergences by |diffPct|
        List<Map<String, Object>> topDivergences = comparisons.stream()
                .filter(c -> c.get("diffPct") instanceof Number)
                .sorted((a, b) -> Integer.compare(
                        Math.abs(((Number) b.get("diffPct")).intValue()),
                        Math.abs(((Number) a.get("diffPct")).intValue())))
                .limit(3)
                .map(c -> mapOf(
                        "title", c.get("title"),
                        "myPrice", c.get("myPrice"),
                        "competitorsAvgPrice", c.get("competitorsAvgPrice"),
                        "diffPct", c.get("diffPct"),
                        "diffRub", c.get("diffRub")
                ))
                .toList();

        String pricingConclusion;
        if (topDivergences.isEmpty()) {
            pricingConclusion = "Сопоставьте услуги с прайсами конкурентов, чтобы увидеть точные расхождения по ценам.";
        } else {
            Map<String, Object> top = topDivergences.get(0);
            int tp = ((Number) top.get("diffPct")).intValue();
            String dirWord = tp < 0 ? "дешевле конкурентов на " + Math.abs(tp) + "%" : "дороже конкурентов на " + tp + "%";
            pricingConclusion = "Наибольшее расхождение — по услуге «" + top.get("title") + "»: у вас " + dirWord + ".";
        }

        // Popular services competitors have that target doesn't
        Map<String, List<Double>> missMap = new HashMap<>();
        for (long cid : compIds) {
            for (var se : canonicalPrices.getOrDefault(cid, Map.of()).entrySet()) {
                String code = se.getKey();
                if (rawMyCodes.contains(code)) continue;
                if (!myClusters.isEmpty() && !myClusters.contains(codeCluster.get(code))) continue;
                double mVal = median(se.getValue());
                if (mVal < 500) continue;
                missMap.computeIfAbsent(code, k -> new ArrayList<>()).add(mVal);
            }
        }
        List<Map<String, Object>> missing = missMap.entrySet().stream()
                .filter(e -> e.getValue().size() >= 2)
                .sorted((a, b) -> Integer.compare(b.getValue().size(), a.getValue().size()))
                .limit(10)
                .map(e -> mapOf(
                        "code", e.getKey(),
                        "title", codeTitle.getOrDefault(e.getKey(), e.getKey()),
                        "compsWith", e.getValue().size(),
                        "totalComps", compIds.size(),
                        "avgPrice", Math.round(median(e.getValue())),
                        "fromPrice", Math.round(Collections.min(e.getValue())),
                        "toPrice", Math.round(Collections.max(e.getValue()))
                ))
                .toList();

        // Price shifts in period (30 days on Horizon / 14 days default)
        int shiftDays = ws.plan().historyDays() >= 14 ? 30 : 14;
        List<Map<String, Object>> shifts = new ArrayList<>();
        if (!compIds.isEmpty()) {
            String cIn = String.join(",", Collections.nCopies(compIds.size(), "?"));
            jdbc.query("""
                    WITH closed AS (
                        SELECT company_id, service_id, price_min AS old_p, valid_to
                        FROM collect.service_price_history
                        WHERE company_id IN (""" + cIn + """
                        ) AND valid_to IS NOT NULL AND valid_to >= CURRENT_DATE - """ + shiftDays + """
                          AND price_min IS NOT NULL AND price_min > 0
                    )
                    SELECT cl.company_id, s.canonical_code, s.name AS raw_name, cl.old_p, s.price_min AS new_p, cl.valid_to
                    FROM closed cl
                    JOIN collect.salon_services s ON s.id = cl.service_id
                    WHERE s.is_active = TRUE AND s.price_min IS NOT NULL AND s.price_min > 0
                      AND ABS(s.price_min - cl.old_p) >= 100
                      AND ABS(s.price_min - cl.old_p) / GREATEST(s.price_min, cl.old_p) >= 0.05
                    ORDER BY cl.valid_to DESC
                    LIMIT 100
                    """, rs -> {
                long cid = rs.getLong("company_id");
                long oldP = Math.round(rs.getDouble("old_p"));
                long newP = Math.round(rs.getDouble("new_p"));
                int pct = oldP > 0 ? (int) Math.round((newP - oldP) * 100.0 / oldP) : 0;
                shifts.add(mapOf(
                        "companyId", cid,
                        "date", rs.getDate("valid_to").toLocalDate().format(DD_MM),
                        "salonName", profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid),
                        "serviceTitle", rs.getString("raw_name"),
                        "oldPrice", oldP,
                        "newPrice", newP,
                        "diffPct", pct
                ));
            }, compIds.toArray());
        }

        // Full catalogs for "Add / Edit Service" modal
        List<Map<String, Object>> myCatalog = ownSvcs.stream().map(s -> mapOf(
                "id", s.id(),
                "name", s.name(),
                "category", s.category(),
                "price", Math.round(s.midPrice()),
                "priceLabel", s.priceLabel(),
                "alreadyAdded", addedIds.contains(s.id())
        )).toList();

        Map<String, List<Map<String, Object>>> compCatalogs = new LinkedHashMap<>();
        for (var e : compSvcsMap.entrySet()) {
            compCatalogs.put(String.valueOf(e.getKey()), e.getValue().stream().map(s -> mapOf(
                    "id", s.id(),
                    "name", s.name(),
                    "category", s.category(),
                    "price", Math.round(s.midPrice()),
                    "priceLabel", s.priceLabel()
            )).toList());
        }

        return mapOf(
                "salonName", ws.name(),
                "priceLevelLabel", priceLevelLabel,
                "priceLevelNote", priceLevelNote,
                "avgDiffPct", avgDiffPct,
                "topDivergences", topDivergences,
                "pricingConclusion", pricingConclusion,
                "comparisons", comparisons,
                "usedServicesCount", comparisons.size(),
                "servicesLimit", limit,
                "canAddMoreServices", comparisons.size() < limit,
                "isTopTariff", "horizon".equals(ws.plan().code()),
                "competitors", competitors,
                "myCatalog", myCatalog,
                "competitorCatalogs", compCatalogs,
                "missingServices", missing,
                "priceShifts30d", shifts,
                "priceShiftDays", shiftDays,
                "matchingPending", matchingPending,
                "planCapabilities", buildPlanCapabilities(ws.plan())
        );
    }

    public Map<String, Object> saveServiceComparisonRow(long workspaceId, long ownServiceId, Map<Long, Long> competitorPairs) {
        // Ensure PixieCore has materialized ranks/AUTO pairs BEFORE opening the write transaction (prevents FOR UPDATE deadlock)
        WorkspaceCtx wsPre = loadWorkspace(workspaceId);
        List<Long> preComps = loadTrackedCompetitorIds(wsPre.workspaceId(), wsPre.companyId(), wsPre.totalCompetitorsLimit());
        ensureWorkspaceMatchesFresh(workspaceId, preComps);

        runInTx(() -> {
            jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
            WorkspaceCtx ws = loadWorkspace(workspaceId);
            Integer ownOk = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM collect.salon_services WHERE id = ? AND company_id = ?",
                    Integer.class, ownServiceId, ws.companyId());
            if (ownOk == null || ownOk == 0) {
                throw new IllegalArgumentException("Услуга не принадлежит вашему салону");
            }
            if (competitorPairs != null && competitorPairs.size() > 30) {
                throw new IllegalArgumentException("Слишком много пар сопоставления (максимум 30)");
            }

            // If this is the first manual edit, materialize the initial ranked rows into saas.tracked_services (pure SQL, no HTTP!)
            materializeInitialServiceRowsInTx(workspaceId, ws);

            boolean hasOwnCol = supportsOwnServiceId();
            String rowKey = SVC_ROW_PREFIX + ownServiceId;
            List<Long> existingOwnIds = new ArrayList<>();
            if (hasOwnCol) {
                jdbc.query("""
                        SELECT canonical_code, own_service_id FROM saas.tracked_services
                        WHERE workspace_id = ? AND is_active = TRUE
                          AND (own_service_id IS NOT NULL OR canonical_code LIKE 'SVC:%')
                        ORDER BY sort_order ASC, id ASC
                        """, rs -> {
                    long oid = rs.getLong("own_service_id");
                    if (!rs.wasNull() && oid > 0) {
                        if (!existingOwnIds.contains(oid)) existingOwnIds.add(oid);
                        return;
                    }
                    String c = rs.getString("canonical_code");
                    if (c != null && c.startsWith(SVC_ROW_PREFIX)) {
                        try {
                            long sid = Long.parseLong(c.substring(SVC_ROW_PREFIX.length()));
                            if (!existingOwnIds.contains(sid)) existingOwnIds.add(sid);
                        } catch (NumberFormatException ignored) {}
                    }
                }, workspaceId);
            } else {
                jdbc.query(
                        "SELECT canonical_code FROM saas.tracked_services WHERE workspace_id = ? AND is_active = TRUE AND canonical_code LIKE 'SVC:%' ORDER BY sort_order ASC, id ASC",
                        rs -> {
                            String c = rs.getString("canonical_code");
                            try {
                                long sid = Long.parseLong(c.substring(SVC_ROW_PREFIX.length()));
                                if (!existingOwnIds.contains(sid)) existingOwnIds.add(sid);
                            } catch (NumberFormatException ignored) {}
                        }, workspaceId);
            }

            boolean isNewRow = !existingOwnIds.contains(ownServiceId);
            if (isNewRow && existingOwnIds.size() >= ws.plan().servicesLimit()) {
                throw new IllegalArgumentException("Достигнут лимит тарифа (" + ws.plan().servicesLimit() + " услуг). Удалите лишнюю услугу или перейдите на старший тариф.");
            }

            if (isNewRow) {
                String svcName = jdbc.queryForObject("SELECT name FROM collect.salon_services WHERE id = ?", String.class, ownServiceId);
                String safeName = svcName == null ? rowKey : svcName.replaceAll("\\s+", " ").trim();
                if (hasOwnCol) {
                    // Re-activate existing row by own_service_id first so V30 partial unique index never throws 500
                    int reactivated = jdbc.update("""
                            UPDATE saas.tracked_services
                            SET is_active = true, title_ru = ?, sort_order = ?
                            WHERE workspace_id = ? AND own_service_id = ?
                            """, safeName, existingOwnIds.size() + 1, workspaceId, ownServiceId);
                    if (reactivated == 0) {
                        jdbc.update("""
                                INSERT INTO saas.tracked_services (workspace_id, canonical_code, own_service_id, title_ru, sort_order, is_active)
                                VALUES (?, ?, ?, ?, ?, true)
                                ON CONFLICT (workspace_id, canonical_code) DO UPDATE
                                SET is_active = true, own_service_id = EXCLUDED.own_service_id, title_ru = EXCLUDED.title_ru
                                """, workspaceId, rowKey, ownServiceId, safeName, existingOwnIds.size() + 1);
                    }
                } else {
                    jdbc.update("""
                            INSERT INTO saas.tracked_services (workspace_id, canonical_code, title_ru, sort_order, is_active)
                            VALUES (?, ?, ?, ?, true)
                            ON CONFLICT (workspace_id, canonical_code) DO UPDATE SET is_active = true, title_ru = EXCLUDED.title_ru
                            """, workspaceId, rowKey, safeName, existingOwnIds.size() + 1);
                }
            }

            // Save explicit MANUAL pairs and mark intentionally emptied tracked competitors as EXCLUDED
            List<Long> allowedCompList = loadTrackedCompetitorIds(workspaceId, ws.companyId(), ws.totalCompetitorsLimit());
            Set<Long> allowedCompIds = new HashSet<>(allowedCompList);
            boolean v31 = supportsV31Matching();
            jdbc.update("DELETE FROM saas.anchor_pairs WHERE workspace_id = ? AND own_service_id = ?", workspaceId, ownServiceId);
            Set<Long> savedComps = new HashSet<>();
            if (competitorPairs != null) {
                for (var e : competitorPairs.entrySet()) {
                    Long compCid = e.getKey();
                    Long compSid = e.getValue();
                    if (compCid == null || compSid == null || compSid <= 0 || !allowedCompIds.contains(compCid)) continue;
                    Integer ok = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM collect.salon_services WHERE id = ? AND company_id = ? AND is_active = TRUE",
                            Integer.class, compSid, compCid);
                    if (ok != null && ok > 0) {
                        if (v31) {
                            jdbc.update("""
                                    INSERT INTO saas.anchor_pairs (workspace_id, own_service_id, comp_company_id, comp_service_id, match_score, approved, match_source, updated_at)
                                    VALUES (?, ?, ?, ?, 100.0, true, 'MANUAL', clock_timestamp())
                                    ON CONFLICT (workspace_id, own_service_id, comp_company_id) DO UPDATE
                                    SET comp_service_id = EXCLUDED.comp_service_id, match_score = 100.0, approved = true, match_source = 'MANUAL', updated_at = clock_timestamp()
                                    """, workspaceId, ownServiceId, compCid, compSid);
                        } else {
                            jdbc.update("""
                                    INSERT INTO saas.anchor_pairs (workspace_id, own_service_id, comp_company_id, comp_service_id, match_score, approved)
                                    VALUES (?, ?, ?, ?, 100.0, true)
                                    """, workspaceId, ownServiceId, compCid, compSid);
                        }
                        savedComps.add(compCid);
                    }
                }
            }
            if (v31) {
                for (long compCid : allowedCompList) {
                    if (savedComps.contains(compCid)) continue;
                    jdbc.update("""
                            INSERT INTO saas.anchor_pairs (workspace_id, own_service_id, comp_company_id, comp_service_id, match_score, approved, match_source, updated_at)
                            VALUES (?, ?, ?, NULL, 0.0, true, 'EXCLUDED', clock_timestamp())
                            ON CONFLICT (workspace_id, own_service_id, comp_company_id) DO UPDATE
                            SET comp_service_id = NULL, match_score = 0.0, approved = true, match_source = 'EXCLUDED', updated_at = clock_timestamp()
                            """, workspaceId, ownServiceId, compCid);
                }
            }
        });

        evictWorkspace(workspaceId);
        return getPricing(workspaceId);
    }

    public Map<String, Object> removeServiceComparisonRow(long workspaceId, long ownServiceId) {
        // Ensure PixieCore has materialized ranks/AUTO pairs BEFORE opening the write transaction
        WorkspaceCtx wsPre = loadWorkspace(workspaceId);
        List<Long> preComps = loadTrackedCompetitorIds(wsPre.workspaceId(), wsPre.companyId(), wsPre.totalCompetitorsLimit());
        ensureWorkspaceMatchesFresh(workspaceId, preComps);

        boolean[] needRematch = {false};
        runInTx(() -> {
            jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
            WorkspaceCtx ws = loadWorkspace(workspaceId);
            materializeInitialServiceRowsInTx(workspaceId, ws);
            if (supportsOwnServiceId()) {
                jdbc.update("DELETE FROM saas.tracked_services WHERE workspace_id = ? AND (own_service_id = ? OR canonical_code = ?)",
                        workspaceId, ownServiceId, SVC_ROW_PREFIX + ownServiceId);
            } else {
                jdbc.update("DELETE FROM saas.tracked_services WHERE workspace_id = ? AND canonical_code = ?",
                        workspaceId, SVC_ROW_PREFIX + ownServiceId);
            }
            if (supportsV31Matching()) {
                // Remove only user overrides (MANUAL/EXCLUDED); keep AUTO rows intact and refresh AUTO if overrides existed
                int deletedOverrides = jdbc.update("""
                        DELETE FROM saas.anchor_pairs
                        WHERE workspace_id = ? AND own_service_id = ? AND COALESCE(match_source, 'MANUAL') <> 'AUTO'
                        """, workspaceId, ownServiceId);
                if (deletedOverrides > 0) {
                    markRematchNeededInTx(workspaceId);
                    needRematch[0] = true;
                }
            } else {
                jdbc.update("DELETE FROM saas.anchor_pairs WHERE workspace_id = ? AND own_service_id = ?",
                        workspaceId, ownServiceId);
            }
        });
        if (needRematch[0] && matchingClient != null) {
            matchingClient.requestRematch(workspaceId, false);
        }
        evictWorkspace(workspaceId);
        return getPricing(workspaceId);
    }

    /**
     * Pure-SQL in-transaction materialization of initial tracked services when {@code saas.tracked_services}
     * is empty before the first manual edit. Never calls PixieCore over HTTP while holding {@code FOR UPDATE}.
     */
    private void materializeInitialServiceRowsInTx(long workspaceId, WorkspaceCtx ws) {
        boolean hasOwnCol = supportsOwnServiceId();
        Integer cnt = hasOwnCol
                ? jdbc.queryForObject(
                        "SELECT COUNT(*) FROM saas.tracked_services WHERE workspace_id = ? AND is_active = TRUE AND (own_service_id IS NOT NULL OR canonical_code LIKE 'SVC:%')",
                        Integer.class, workspaceId)
                : jdbc.queryForObject(
                        "SELECT COUNT(*) FROM saas.tracked_services WHERE workspace_id = ? AND is_active = TRUE AND canonical_code LIKE 'SVC:%'",
                        Integer.class, workspaceId);
        if (cnt != null && cnt > 0) return;

        int limit = ws.plan().servicesLimit();
        List<Map<String, Object>> seedRows = new ArrayList<>();
        if (supportsV31Matching()) {
            seedRows = jdbc.queryForList("""
                    SELECT r.own_service_id AS sid, s.name AS title
                    FROM saas.workspace_service_ranks r
                    JOIN collect.salon_services s ON s.id = r.own_service_id
                    WHERE r.workspace_id = ? AND r.is_primary_grade = TRUE
                      AND s.company_id = ? AND s.is_active = TRUE
                      AND (COALESCE(s.price_min, 0) > 0 OR COALESCE(s.price_max, 0) > 0)
                    ORDER BY r.is_recommended DESC, r.rank_order ASC
                    LIMIT ?
                    """, workspaceId, ws.companyId(), limit);
        }
        if (seedRows.isEmpty()) {
            seedRows = jdbc.queryForList("""
                    SELECT id AS sid, name AS title
                    FROM collect.salon_services
                    WHERE company_id = ? AND is_active = TRUE
                      AND (COALESCE(price_min, 0) > 0 OR COALESCE(price_max, 0) > 0)
                    ORDER BY COALESCE(display_order, 9999) ASC, id ASC
                    LIMIT ?
                    """, ws.companyId(), limit);
        }
        int ord = 1;
        for (var row : seedRows) {
            Long sid = row.get("sid") instanceof Number n ? n.longValue() : null;
            if (sid == null) continue;
            String title = String.valueOf(row.getOrDefault("title", "")).replaceAll("\\s+", " ").trim();
            if (hasOwnCol) {
                jdbc.update("""
                        INSERT INTO saas.tracked_services (workspace_id, canonical_code, own_service_id, title_ru, sort_order, is_active)
                        VALUES (?, ?, ?, ?, ?, true)
                        ON CONFLICT (workspace_id, canonical_code) DO UPDATE SET is_active = true, own_service_id = EXCLUDED.own_service_id
                        """, workspaceId, SVC_ROW_PREFIX + sid, sid, title, ord++);
            } else {
                jdbc.update("""
                        INSERT INTO saas.tracked_services (workspace_id, canonical_code, title_ru, sort_order, is_active)
                        VALUES (?, ?, ?, ?, true)
                        ON CONFLICT (workspace_id, canonical_code) DO UPDATE SET is_active = true
                        """, workspaceId, SVC_ROW_PREFIX + sid, title, ord++);
            }
        }
    }

    public Map<String, Long> suggestCompetitorMatches(long workspaceId, long ownServiceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        List<Long> compIds = loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), ws.totalCompetitorsLimit());
        if (compIds.isEmpty()) return Map.of();
        ensureWorkspaceMatchesFresh(workspaceId, compIds);

        Map<Long, Long> stored = new HashMap<>();
        if (supportsV31Matching()) {
            jdbc.query("""
                    SELECT ap.comp_company_id, ap.comp_service_id
                    FROM saas.anchor_pairs ap
                    JOIN collect.salon_services s ON s.id = ap.comp_service_id AND s.is_active = TRUE
                    WHERE ap.workspace_id = ?
                      AND ap.own_service_id = ?
                      AND ap.comp_service_id IS NOT NULL
                      AND COALESCE(ap.match_source, 'MANUAL') <> 'EXCLUDED'
                    """, rs -> {
                stored.put(rs.getLong("comp_company_id"), rs.getLong("comp_service_id"));
            }, workspaceId, ownServiceId);
        } else {
            jdbc.query("""
                    SELECT ap.comp_company_id, ap.comp_service_id
                    FROM saas.anchor_pairs ap
                    JOIN collect.salon_services s ON s.id = ap.comp_service_id AND s.is_active = TRUE
                    WHERE ap.workspace_id = ? AND ap.own_service_id = ? AND ap.approved = TRUE
                    """, rs -> {
                stored.put(rs.getLong("comp_company_id"), rs.getLong("comp_service_id"));
            }, workspaceId, ownServiceId);
        }

        Map<String, Long> out = new LinkedHashMap<>();
        for (long cid : compIds) {
            out.put(String.valueOf(cid), stored.get(cid));
        }
        return out;
    }

    public Map<String, Object> saveTrackedServices(long workspaceId, List<String> canonicalCodes) {
        runInTx(() -> {
            jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
            WorkspaceCtx ws = loadWorkspace(workspaceId);
            int svcLimit = ws.plan().servicesLimit();
            List<String> clean = canonicalCodes == null ? List.of()
                    : canonicalCodes.stream()
                    .filter(s -> s != null && !s.isBlank() && s.trim().length() <= 80)
                    .map(String::trim)
                    .distinct()
                    .limit(svcLimit)
                    .toList();
            if (clean.isEmpty()) {
                throw new IllegalArgumentException("Выберите хотя бы одну услугу для отслеживания");
            }
            jdbc.update("DELETE FROM saas.tracked_services WHERE workspace_id = ?", workspaceId);
            Map<String, String> titles = new HashMap<>();
            jdbc.query("SELECT canonical_code, MIN(title_ru) AS t FROM collect.service_taxonomy GROUP BY canonical_code",
                    rs -> { titles.put(rs.getString("canonical_code"), cleanTitle(rs.getString("t"))); });
            int ord = 1;
            for (String code : clean) {
                jdbc.update("""
                        INSERT INTO saas.tracked_services (workspace_id, canonical_code, title_ru, sort_order, is_active)
                        VALUES (?, ?, ?, ?, true)
                        """, workspaceId, code, titles.getOrDefault(code, code), ord++);
            }
            markRematchNeededInTx(workspaceId);
        });
        if (matchingClient != null) {
            matchingClient.requestRematch(workspaceId, false);
        }
        evictWorkspace(workspaceId);
        return getPricing(workspaceId);
    }

    // =========================================================================
    // 4b. Manual Service-to-Service Matching Matrix (saas.anchor_pairs)
    // =========================================================================
    public Map<String, Object> getServiceMatchingMatrix(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        List<Long> compIds = loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), ws.totalCompetitorsLimit());
        List<Long> allIds = new ArrayList<>();
        allIds.add(ws.companyId());
        allIds.addAll(compIds);

        ensureWorkspaceMatchesFresh(workspaceId, compIds);
        Map<Long, Map<String, Object>> profiles = loadCompanyProfiles(allIds);
        Map<Long, Map<Long, StoredMatch>> allPairs = loadAllAnchorPairs(workspaceId);

        List<Map<String, Object>> competitors = new ArrayList<>();
        for (long cid : compIds) {
            Map<String, Object> prof = profiles.getOrDefault(cid, Map.of());
            competitors.add(mapOf(
                    "companyId", cid,
                    "name", prof.getOrDefault("name", "Салон #" + cid)
            ));
        }

        String in = String.join(",", Collections.nCopies(allIds.size(), "?"));
        record SvcItem(long id, long companyId, String name, String category, String canonicalCode, String clusterCode, Double price) {}
        List<SvcItem> ownSvcs = new ArrayList<>();
        Map<Long, List<SvcItem>> compSvcsMap = new LinkedHashMap<>();
        Map<Long, SvcItem> byId = new HashMap<>();
        for (long cid : compIds) compSvcsMap.put(cid, new ArrayList<>());

        jdbc.query("""
                SELECT id, company_id, name, COALESCE(category_name, '') AS cat, canonical_code, cluster_code,
                       CASE WHEN COALESCE(price_min, 0) > 0 AND COALESCE(price_max, 0) > COALESCE(price_min, 0)
                            THEN (price_min + price_max) / 2.0
                            ELSE COALESCE(NULLIF(GREATEST(price_min, 0), 0), NULLIF(GREATEST(price_max, 0), 0)) END AS price
                FROM collect.salon_services
                WHERE company_id IN (""" + in + """
                ) AND is_active = TRUE
                ORDER BY COALESCE(display_order, 9999) ASC, id ASC
                """, rs -> {
            SvcItem item = new SvcItem(
                    rs.getLong("id"),
                    rs.getLong("company_id"),
                    rs.getString("name"),
                    rs.getString("cat"),
                    rs.getString("canonical_code"),
                    rs.getString("cluster_code"),
                    getNullableDouble(rs, "price")
            );
            byId.put(item.id(), item);
            if (item.companyId() == ws.companyId()) {
                if (item.price() != null && item.price() > 0) ownSvcs.add(item);
            } else if (compSvcsMap.containsKey(item.companyId())) {
                if (item.price() != null && item.price() > 0) compSvcsMap.get(item.companyId()).add(item);
            }
        }, allIds.toArray());

        List<Map<String, Object>> rows = new ArrayList<>();
        int manualTotal = 0;
        for (SvcItem own : ownSvcs) {
            Map<Long, StoredMatch> matchesForOwn = allPairs.getOrDefault(own.id(), Map.of());
            List<Map<String, Object>> pairs = new ArrayList<>();
            int matchedCount = 0;
            boolean hasManual = false;
            for (long cid : compIds) {
                StoredMatch sm = matchesForOwn.get(cid);
                SvcItem matched = null;
                String mode = "NONE";
                if (sm != null) {
                    if ("EXCLUDED".equals(sm.source())) {
                        mode = "EXCLUDED";
                        hasManual = true;
                        manualTotal++;
                    } else if (sm.compServiceId() != null) {
                        matched = byId.get(sm.compServiceId());
                        if (matched != null) {
                            mode = sm.source();
                            matchedCount++;
                            if ("MANUAL".equals(mode)) {
                                hasManual = true;
                                manualTotal++;
                            }
                        }
                    }
                }
                pairs.add(mapOf(
                        "compCompanyId", cid,
                        "matchedServiceId", matched == null ? null : matched.id(),
                        "matchedServiceName", matched == null ? null : matched.name(),
                        "matchedPrice", matched == null || matched.price() == null ? null : Math.round(matched.price()),
                        "matchMode", mode
                ));
            }
            rows.add(mapOf(
                    "ownServiceId", own.id(),
                    "name", own.name(),
                    "category", own.category(),
                    "price", own.price() == null ? null : Math.round(own.price()),
                    "canonicalCode", own.canonicalCode(),
                    "matchedCount", matchedCount,
                    "hasManual", hasManual,
                    "pairs", pairs
            ));
        }

        rows.sort(Comparator.comparing((Map<String, Object> r) -> !Boolean.TRUE.equals(r.get("hasManual")))
                .thenComparing((Map<String, Object> r) -> -((Number) r.get("matchedCount")).intValue())
                .thenComparing(r -> String.valueOf(r.get("name"))));

        Map<String, List<Map<String, Object>>> compCatalogs = new LinkedHashMap<>();
        for (var e : compSvcsMap.entrySet()) {
            List<Map<String, Object>> list = e.getValue().stream()
                    .map(s -> mapOf(
                            "id", s.id(),
                            "name", s.name(),
                            "category", s.category(),
                            "price", s.price() == null ? null : Math.round(s.price())
                    ))
                    .toList();
            compCatalogs.put(String.valueOf(e.getKey()), list);
        }

        return mapOf(
                "competitors", competitors,
                "rows", rows,
                "competitorServices", compCatalogs,
                "totalOwnServices", rows.size(),
                "manualMatchesCount", manualTotal
        );
    }

    public Map<String, Object> saveServiceMatch(long workspaceId, long ownServiceId, long compCompanyId, Long compServiceId) {
        boolean resetToAuto = compServiceId == null || compServiceId <= 0;
        runInTx(() -> {
            jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
            WorkspaceCtx ws = loadWorkspace(workspaceId);
            List<Long> allowedComps = loadTrackedCompetitorIds(workspaceId, ws.companyId(), ws.totalCompetitorsLimit());
            if (!allowedComps.contains(compCompanyId)) {
                throw new IllegalArgumentException("Этот салон не входит в список отслеживаемых конкурентов");
            }
            Integer ownOk = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM collect.salon_services WHERE id = ? AND company_id = ?",
                    Integer.class, ownServiceId, ws.companyId());
            if (ownOk == null || ownOk == 0) {
                throw new IllegalArgumentException("Услуга не принадлежит вашему салону");
            }

            jdbc.update("""
                    DELETE FROM saas.anchor_pairs
                    WHERE workspace_id = ? AND own_service_id = ? AND comp_company_id = ?
                    """, workspaceId, ownServiceId, compCompanyId);

            if (!resetToAuto) {
                Integer compOk = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM collect.salon_services WHERE id = ? AND company_id = ? AND is_active = TRUE",
                        Integer.class, compServiceId, compCompanyId);
                if (compOk == null || compOk == 0) {
                    throw new IllegalArgumentException("Выбранная услуга не принадлежит этому конкуренту");
                }
                if (supportsV31Matching()) {
                    jdbc.update("""
                            INSERT INTO saas.anchor_pairs (workspace_id, own_service_id, comp_company_id, comp_service_id, match_score, approved, match_source, updated_at)
                            VALUES (?, ?, ?, ?, 100.0, true, 'MANUAL', clock_timestamp())
                            ON CONFLICT (workspace_id, own_service_id, comp_company_id) DO UPDATE
                            SET comp_service_id = EXCLUDED.comp_service_id, match_score = 100.0, approved = true, match_source = 'MANUAL', updated_at = clock_timestamp()
                            """, workspaceId, ownServiceId, compCompanyId, compServiceId);
                } else {
                    jdbc.update("""
                            INSERT INTO saas.anchor_pairs (workspace_id, own_service_id, comp_company_id, comp_service_id, match_score, approved)
                            VALUES (?, ?, ?, ?, 100.0, true)
                            """, workspaceId, ownServiceId, compCompanyId, compServiceId);
                }
            } else {
                markRematchNeededInTx(workspaceId);
            }
        });
        if (resetToAuto && matchingClient != null) {
            matchingClient.requestRematch(workspaceId, false);
        }
        evictWorkspace(workspaceId);
        return getServiceMatchingMatrix(workspaceId);
    }

    private record StoredMatch(Long compServiceId, String source) {}

    private Map<Long, Map<Long, StoredMatch>> loadAllAnchorPairs(long workspaceId) {
        Map<Long, Map<Long, StoredMatch>> out = new LinkedHashMap<>();
        if (supportsV31Matching()) {
            jdbc.query("""
                    SELECT own_service_id, comp_company_id, comp_service_id,
                           COALESCE(match_source, CASE WHEN approved THEN 'MANUAL' ELSE 'AUTO' END) AS src
                    FROM saas.anchor_pairs
                    WHERE workspace_id = ?
                    ORDER BY id ASC
                    """, rs -> {
                long csidVal = rs.getLong("comp_service_id");
                Long csid = rs.wasNull() ? null : csidVal;
                out.computeIfAbsent(rs.getLong("own_service_id"), k -> new LinkedHashMap<>())
                        .put(rs.getLong("comp_company_id"), new StoredMatch(csid, rs.getString("src")));
            }, workspaceId);
        } else {
            jdbc.query("""
                    SELECT own_service_id, comp_company_id, comp_service_id
                    FROM saas.anchor_pairs
                    WHERE workspace_id = ? AND approved = TRUE AND comp_service_id IS NOT NULL
                    ORDER BY id ASC
                    """, rs -> {
                long csid = rs.getLong("comp_service_id");
                if (rs.wasNull() || csid <= 0) return;
                out.computeIfAbsent(rs.getLong("own_service_id"), k -> new LinkedHashMap<>())
                        .put(rs.getLong("comp_company_id"), new StoredMatch(csid, "MANUAL"));
            }, workspaceId);
        }
        return out;
    }

    /**
     * Legacy helper preserved for backward-compatible unit tests.
     * <ul>
     *   <li>If the workspace has no explicit service rows, auto-match is always enabled.</li>
     *   <li>If a manual pair exists for this (ownService, competitor), never override it.</li>
     *   <li>If this own service has never been manually matched (e.g. selected in Mini App
     *       without populating {@code saas.anchor_pairs}), auto-match all competitors.</li>
     *   <li>If a competitor was newly added and has no manual pairs anywhere in the workspace,
     *       auto-match for that new competitor without disturbing previously configured ones.</li>
     *   <li>Otherwise (row has manual pairs AND competitor already participates in manual config,
     *       meaning the user intentionally left this cell empty), keep it empty.</li>
     * </ul>
     */
    public static boolean shouldAutoMatchPricingCell(
            boolean hasExplicitConfig,
            Map<Long, Long> manualForOwn,
            Set<Long> manualConfiguredCompIds,
            long compCompanyId
    ) {
        if (!hasExplicitConfig) return true;
        if (manualForOwn != null && manualForOwn.containsKey(compCompanyId)) return false;
        return (manualForOwn == null || manualForOwn.isEmpty())
                || (manualConfiguredCompIds == null || !manualConfiguredCompIds.contains(compCompanyId));
    }

    // =========================================================================
    // 4c. CSV Export (Тариф Горизонт)
    // =========================================================================
    @SuppressWarnings("unchecked")
    public String exportPricingCsv(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        if (!ws.plan().csvExportEnabled()) {
            throw new IllegalStateException("Выгрузка данных в Excel / CSV доступна на тарифе «Горизонт»");
        }
        Map<String, Object> pricing = getPricing(workspaceId);
        List<Map<String, Object>> comps = (List<Map<String, Object>>) pricing.getOrDefault("comparisons", List.of());
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Услуга;Ваша цена (₽);Средняя у конкурентов (₽);От (₽);До (₽);Разница (₽);Разница (%);Сопоставление\r\n");
        for (var r : comps) {
            sb.append(csvCell(r.get("title"))).append(';')
              .append(csvCell(r.get("myPrice"))).append(';')
              .append(csvCell(r.get("competitorsAvgPrice"))).append(';')
              .append(csvCell(r.get("fromPrice"))).append(';')
              .append(csvCell(r.get("toPrice"))).append(';')
              .append(csvCell(r.get("diffRub"))).append(';')
              .append(csvCell(r.get("diffPct"))).append(';')
              .append("MANUAL".equals(r.get("matchMode")) ? "Вручную" : "Авто")
              .append("\r\n");
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public String exportLoadCsv(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        if (!ws.plan().csvExportEnabled()) {
            throw new IllegalStateException("Выгрузка данных в Excel / CSV доступна на тарифе «Горизонт»");
        }
        Map<String, Object> load = getLoadMatrix(workspaceId);
        List<Map<String, Object>> matrix = (List<Map<String, Object>>) load.getOrDefault("matrix", List.of());
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Салон;Средняя загрузка (%)");
        if (!matrix.isEmpty()) {
            List<Map<String, Object>> firstDays = (List<Map<String, Object>>) matrix.get(0).get("days");
            if (firstDays != null) {
                for (var d : firstDays) sb.append(';').append(csvCell(d.get("dateLabel")));
            }
        }
        sb.append("\r\n");
        for (var row : matrix) {
            sb.append(csvCell(row.get("name"))).append(';').append(csvCell(row.get("avgLoadPct")));
            List<Map<String, Object>> days = (List<Map<String, Object>>) row.get("days");
            if (days != null) {
                for (var d : days) sb.append(';').append(csvCell(d.get("label")));
            }
            sb.append("\r\n");
        }
        return sb.toString();
    }

    private static String csvCell(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v);
        if (!s.isEmpty()) {
            char first = s.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                s = "'" + s;
            }
        }
        s = s.replace("\"", "\"\"");
        return (s.contains(";") || s.contains("\"") || s.contains("\n") || s.contains("\r")) ? "\"" + s + "\"" : s;
    }

    // =========================================================================
    // 5. Team & Reviews (Команда и отзывы)
    // =========================================================================
    public Map<String, Object> getTeamAndReviews(long workspaceId, boolean unansweredOnly) {
        return cached(workspaceId, "team:" + unansweredOnly, () -> computeTeamAndReviews(workspaceId, unansweredOnly));
    }

    private Map<String, Object> computeTeamAndReviews(long workspaceId, boolean unansweredOnly) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        List<Long> compIds = loadTrackedCompetitorIds(ws.workspaceId(), ws.companyId(), ws.totalCompetitorsLimit());
        List<Long> allIds = new ArrayList<>();
        allIds.add(ws.companyId());
        allIds.addAll(compIds);
        Map<Long, Map<String, Object>> profiles = loadCompanyProfiles(allIds);
        int loadPeriodDays = ws.plan().historyDays() >= 14 ? 14 : 7;

        List<Map<String, Object>> competitors = new ArrayList<>();
        for (long cid : compIds) {
            competitors.add(mapOf(
                    "companyId", cid,
                    "name", profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid)
            ));
        }

        // Single batched CTE query for ALL active masters (own salon + all tracked competitors) — zero N+1!
        List<Map<String, Object>> myMasters = new ArrayList<>();
        List<Map<String, Object>> competitorMasters = new ArrayList<>();
        if (!allIds.isEmpty()) {
            String allIn = String.join(",", Collections.nCopies(allIds.size(), "?"));
            Object[] batchArgs = concatArgs(allIds.toArray(), allIds.toArray());
            jdbc.query("""
                    WITH master_loads AS (
                        SELECT master_id, ROUND(AVG(load_pct)) AS avg_load
                        FROM collect.daily_master_load
                        WHERE company_id IN (""" + allIn + """
                        ) AND load_date >= CURRENT_DATE - """ + loadPeriodDays + """
                          AND load_pct IS NOT NULL
                        GROUP BY master_id
                    )
                    SELECT m.id, m.company_id, m.name,
                           COALESCE(m.specialization, m.post, '') AS role_txt,
                           COALESCE(m.has_real_photo, false) AS has_photo,
                           NULLIF(TRIM(COALESCE(m.photo_url, '')), '') AS photo_url,
                           COALESCE(m.zero_slots_streak_days, 0) AS zero_days,
                           ml.avg_load
                    FROM collect.salon_masters m
                    LEFT JOIN master_loads ml ON ml.master_id = m.id
                    WHERE m.company_id IN (""" + allIn + """
                    ) AND m.hr_status = 'ACTIVE'
                    ORDER BY m.company_id ASC, m.name ASC
                    """, rs -> {
                long cid = rs.getLong("company_id");
                String rawPhoto = rs.getString("photo_url");
                String safePhoto = (rawPhoto != null && (rawPhoto.startsWith("https://") || rawPhoto.startsWith("http://"))) ? rawPhoto : null;
                boolean hasPhoto = rs.getBoolean("has_photo") && safePhoto != null;
                Map<String, Object> m = mapOf(
                        "id", rs.getLong("id"),
                        "companyId", cid,
                        "salonName", profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid),
                        "name", rs.getString("name"),
                        "role", rs.getString("role_txt"),
                        "hasPhoto", hasPhoto,
                        "photoUrl", safePhoto,
                        "zeroSlotsDays", rs.getInt("zero_days"),
                        "avgLoad7d", rs.getObject("avg_load")
                );
                if (cid == ws.companyId()) {
                    myMasters.add(m);
                } else {
                    competitorMasters.add(m);
                }
            }, batchArgs);
            // Keep competitor masters ordered cleanly by tracked competitor order, then name
            Map<Long, Integer> compOrder = new HashMap<>();
            for (int i = 0; i < compIds.size(); i++) compOrder.put(compIds.get(i), i);
            competitorMasters.sort(Comparator
                    .comparingInt((Map<String, Object> m) -> compOrder.getOrDefault(((Number) m.get("companyId")).longValue(), 999))
                    .thenComparing(m -> String.valueOf(m.getOrDefault("name", ""))));
        }

        // Competitors HR events (14 days)
        int hrPeriodDays = 14;
        List<Map<String, Object>> hrEvents = new ArrayList<>();
        if (!compIds.isEmpty()) {
            String cIn = String.join(",", Collections.nCopies(compIds.size(), "?"));
            jdbc.query("""
                    SELECT hr.detected_at::date AS dt, hr.company_id, hr.event_type,
                           STRING_AGG(DISTINCT COALESCE(NULLIF(TRIM(m.name), ''), 'Мастер'), ', ') AS names
                    FROM collect.master_hr_events hr
                    LEFT JOIN collect.salon_masters m ON m.id = hr.master_id
                    WHERE hr.company_id IN (""" + cIn + """
                    ) AND hr.detected_at >= NOW() - INTERVAL '14 days'
                      AND hr.event_type IN ('JOINED', 'FIRED')
                    GROUP BY 1, 2, 3
                    HAVING COUNT(*) BETWEEN 1 AND 3
                    ORDER BY dt DESC
                    LIMIT 60
                    """, rs -> {
                long cid = rs.getLong("company_id");
                String ev = rs.getString("event_type");
                hrEvents.add(mapOf(
                        "companyId", cid,
                        "date", rs.getDate("dt").toLocalDate().format(DD_MM),
                        "salonName", profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid),
                        "eventType", ev,
                        "eventLabel", "JOINED".equals(ev) ? "Новый мастер в записи" : "Перестал(а) появляться в записи",
                        "masters", rs.getString("names")
                ));
            }, compIds.toArray());
        }

        boolean hasHrAddon = false;
        try {
            Integer hrCnt = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM saas.addon_orders WHERE workspace_id = ? AND addon_code = 'helper_hr' AND status IN ('ACTIVE', 'PAID', 'PREORDER')",
                    Integer.class, workspaceId);
            hasHrAddon = hrCnt != null && hrCnt > 0;
        } catch (Exception ignored) {}

        Map<String, Object> myProfile = profiles.getOrDefault(ws.companyId(), Map.of());
        String myYandexUrl = (String) myProfile.get("yandexUrl");
        String myTwoGisUrl = (String) myProfile.get("twoGisUrl");

        // Own reviews
        String revSql = """
                SELECT source, rating, author, text, reply_text, published_at
                FROM collect.map_reviews
                WHERE company_id = ?
                """ + (unansweredOnly ? " AND (reply_text IS NULL OR TRIM(reply_text) = '') " : "") + """
                ORDER BY published_at DESC NULLS LAST
                LIMIT 30
                """;
        List<Map<String, Object>> myReviews = jdbc.query(revSql, (rs, i) -> {
            String src = rs.getString("source");
            boolean is2g = src != null && src.toLowerCase(Locale.ROOT).contains("2gis");
            String srcRu = is2g ? "2ГИС" : "Яндекс Карты";
            Timestamp ts = rs.getTimestamp("published_at");
            String reply = rs.getString("reply_text");
            return mapOf(
                    "source", srcRu,
                    "rating", rs.getInt("rating"),
                    "author", Optional.ofNullable(rs.getString("author")).orElse("Клиент"),
                    "text", Optional.ofNullable(rs.getString("text")).orElse("Оценка без текста"),
                    "hasReply", reply != null && !reply.isBlank(),
                    "url", is2g ? myTwoGisUrl : myYandexUrl,
                    "date", ts == null ? "—" : ts.toLocalDateTime().toLocalDate().format(DD_MM_YYYY)
            );
        }, ws.companyId());

        long unansweredCount = myReviews.stream().filter(r -> !Boolean.TRUE.equals(r.get("hasReply"))).count();
        Map<Long, Integer> myRev90Map = loadReviews90d(List.of(ws.companyId()));
        Map<String, Object> ratingsSummary = mapOf(
                "yandexRating", myProfile.get("yandexRating"),
                "yandexReviews", myProfile.getOrDefault("yandexReviews", 0),
                "yandexUrl", myYandexUrl,
                "twoGisRating", myProfile.get("twoGisRating"),
                "twoGisReviews", myProfile.getOrDefault("twoGisReviews", 0),
                "twoGisUrl", myTwoGisUrl,
                "reviews90d", myRev90Map.getOrDefault(ws.companyId(), 0)
        );

        // Competitors reviews (all ratings 1..5 over 90 days, up to 40) + legacy low reviews subset
        List<Map<String, Object>> compReviews = new ArrayList<>();
        List<Map<String, Object>> compLowReviews = new ArrayList<>();
        if (!compIds.isEmpty()) {
            String cIn = String.join(",", Collections.nCopies(compIds.size(), "?"));
            jdbc.query("""
                    SELECT company_id, source, rating, author, text, published_at
                    FROM collect.map_reviews
                    WHERE company_id IN (""" + cIn + """
                    ) AND rating IS NOT NULL
                      AND text IS NOT NULL AND LENGTH(TRIM(text)) >= 8
                      AND published_at >= NOW() - INTERVAL '90 days'
                    ORDER BY published_at DESC NULLS LAST
                    LIMIT 40
                    """, rs -> {
                long cid = rs.getLong("company_id");
                String src = rs.getString("source");
                boolean is2g = src != null && src.toLowerCase(Locale.ROOT).contains("2gis");
                String srcRu = is2g ? "2ГИС" : "Яндекс Карты";
                int rating = rs.getInt("rating");
                Timestamp ts = rs.getTimestamp("published_at");
                Map<String, Object> cp = profiles.getOrDefault(cid, Map.of());
                Map<String, Object> row = mapOf(
                        "companyId", cid,
                        "salonName", cp.getOrDefault("name", "Салон #" + cid),
                        "source", srcRu,
                        "rating", rating,
                        "author", Optional.ofNullable(rs.getString("author")).orElse("Клиент"),
                        "text", rs.getString("text"),
                        "url", is2g ? cp.get("twoGisUrl") : cp.get("yandexUrl"),
                        "date", ts == null ? "—" : ts.toLocalDateTime().toLocalDate().format(DD_MM_YYYY)
                );
                compReviews.add(row);
                if (rating <= 2 && compLowReviews.size() < 12) {
                    compLowReviews.add(row);
                }
            }, compIds.toArray());
        }

        Map<String, Object> caps = buildPlanCapabilities(ws.plan());
        return mapOf(
                "competitors", competitors,
                "myMasters", myMasters,
                "competitorMasters", competitorMasters,
                "loadPeriodDays", loadPeriodDays,
                "hrEvents", hrEvents,
                "hrPeriodDays", hrPeriodDays,
                "hasHrAddon", hasHrAddon,
                "snapshotDateLabel", caps.get("snapshotDateLabel"),
                "myReviews", myReviews,
                "unansweredCount", unansweredCount,
                "ratingsSummary", ratingsSummary,
                "competitorReviews", compReviews,
                "competitorLowReviews", compLowReviews,
                "reviewsGap", computeReviewsGapUpward(ws.companyId(), compIds, profiles),
                "hrNote", "По YCLIENTS исчезновение мастера фиксируется на следующий день, по DIKIDI — косвенно по отсутствию свободных окон 2–3 недели."
        );
    }

    // =========================================================================
    // 6. Report Archive & On-Demand PDF via Pixie Core
    // =========================================================================
    public List<Map<String, Object>> listReports(long workspaceId) {
        return jdbc.query("""
                SELECT id, report_type, title, file_name, is_first_report, size_bytes, created_at
                FROM saas.report_archive
                WHERE workspace_id = ?
                ORDER BY created_at DESC
                LIMIT 30
                """, (rs, i) -> {
            Timestamp ts = rs.getTimestamp("created_at");
            return mapOf(
                    "id", rs.getLong("id"),
                    "reportType", rs.getString("report_type"),
                    "title", rs.getString("title"),
                    "fileName", rs.getString("file_name"),
                    "isFirstReport", rs.getBoolean("is_first_report"),
                    "sizeKb", Math.max(1, rs.getInt("size_bytes") / 1024),
                    "createdAt", ts == null ? "—" : ts.toLocalDateTime().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
            );
        }, workspaceId);
    }

    public Map<String, Object> getReportPdf(long workspaceId, long reportId) {
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT file_name, pdf_bytes FROM saas.report_archive
                WHERE id = ? AND workspace_id = ?
                """, (rs, i) -> mapOf(
                "fileName", rs.getString("file_name"),
                "bytes", rs.getBytes("pdf_bytes")
        ), reportId, workspaceId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Map<String, Object> generateFreshPdfViaCore(long workspaceId) {
        loadWorkspace(workspaceId);
        long nowMs = System.currentTimeMillis();
        Long lastMs = pdfLastRequestedAt.get(workspaceId);
        if (lastMs != null && (nowMs - lastMs) < PDF_GEN_COOLDOWN_MS) {
            throw new IllegalStateException("Отчёт уже формируется или недавно был создан — подождите несколько секунд.");
        }
        if (!pdfInFlightWorkspaces.add(workspaceId)) {
            throw new IllegalStateException("Отчёт для вашего салона уже формируется — дождитесь завершения.");
        }
        pdfLastRequestedAt.put(workspaceId, nowMs);
        if (pdfLastRequestedAt.size() > MAX_WORKSPACE_GEN_ENTRIES) {
            pdfLastRequestedAt.entrySet().removeIf(e -> (nowMs - e.getValue()) > PDF_GEN_COOLDOWN_MS * 4);
        }
        try {
            Integer existingCnt = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM saas.report_archive WHERE workspace_id = ?",
                    Integer.class, workspaceId);
            boolean isFirst = existingCnt == null || existingCnt == 0;

            String prepBody = mapper.writeValueAsString(Map.of(
                    "isFirstReport", isFirst,
                    "useLlm", true,
                    "idempotencyKey", "cab_" + workspaceId + "_" + (nowMs / PDF_GEN_COOLDOWN_MS)
            ));
            HttpRequest prepReq = HttpRequest.newBuilder()
                    .uri(URI.create(pixieCoreUrl + "/api/integration/v1/workspaces/" + workspaceId + "/reports/prepare"))
                    .header("Content-Type", "application/json")
                    .header("X-Pixie-Api-Key", integrationApiKey)
                    .timeout(Duration.ofSeconds(20))
                    .POST(HttpRequest.BodyPublishers.ofString(prepBody))
                    .build();
            HttpResponse<String> prepResp = http.send(prepReq, HttpResponse.BodyHandlers.ofString());
            if (prepResp.statusCode() < 200 || prepResp.statusCode() >= 300) {
                throw new IllegalStateException("PixieCore вернул HTTP " + prepResp.statusCode());
            }
            JsonNode prepNode = mapper.readTree(prepResp.body());
            String jobId = prepNode.path("jobId").asText("");
            if (jobId.isBlank()) {
                throw new IllegalStateException("PixieCore не вернул jobId");
            }
            String encodedJobId = java.net.URLEncoder.encode(jobId, java.nio.charset.StandardCharsets.UTF_8);

            long deadline = System.currentTimeMillis() + 150_000L;
            int consecutiveErrors = 0;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(1500L);
                HttpRequest pollReq = HttpRequest.newBuilder()
                        .uri(URI.create(pixieCoreUrl + "/api/integration/v1/content-jobs/" + encodedJobId))
                        .header("X-Pixie-Api-Key", integrationApiKey)
                        .timeout(Duration.ofSeconds(15))
                        .GET()
                        .build();
                HttpResponse<String> pollResp = http.send(pollReq, HttpResponse.BodyHandlers.ofString());
                int stCode = pollResp.statusCode();
                if (stCode == 401 || stCode == 403 || stCode == 404) {
                    throw new IllegalStateException("PixieCore вернул HTTP " + stCode + " при проверке задачи");
                }
                if (stCode != 200) {
                    if (++consecutiveErrors >= 5) {
                        throw new IllegalStateException("PixieCore недоступен (HTTP " + stCode + ")");
                    }
                    continue;
                }
                consecutiveErrors = 0;
                JsonNode jobNode = mapper.readTree(pollResp.body());
                String st = jobNode.path("status").asText("");
                if ("READY".equalsIgnoreCase(st)) {
                    JsonNode sum = jobNode.path("resultSummary");
                    long archiveId = sum.path("reportArchiveId").asLong(0);
                    String fileName = sum.path("fileName").asText("Pixie_Report.pdf");
                    long sizeBytes = sum.path("sizeBytes").asLong(0);
                    String title = (isFirst ? "Первый полный отчёт Пикси · " : "Отчёт Пикси · ") + LocalDate.now().format(DD_MM_YYYY);
                    evictWorkspace(workspaceId);
                    return mapOf("id", archiveId, "fileName", fileName, "sizeKb", sizeBytes / 1024, "title", title);
                }
                if ("FAILED".equalsIgnoreCase(st) || "INSUFFICIENT_DATA".equalsIgnoreCase(st)) {
                    String err = jobNode.path("error").asText("");
                    if (err.isBlank()) err = jobNode.path("errorMessage").asText("Ошибка генерации отчёта");
                    throw new IllegalStateException(err);
                }
            }
            throw new IllegalStateException("Превышено время ожидания генерации PDF-отчёта");
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Генерация PDF-отчёта прервана");
        } catch (Exception e) {
            log.warn("Failed to generate workspace PDF via Pixie Core: {}", e.getMessage());
            throw new IllegalStateException("Не удалось сформировать PDF-отчёт: " + e.getMessage());
        } finally {
            pdfInFlightWorkspaces.remove(workspaceId);
        }
    }

    public Map<String, Object> getOrGenerateLatestReportPdf(long workspaceId) {
        List<Long> latestIds = jdbc.query(
                "SELECT id FROM saas.report_archive WHERE workspace_id = ? AND pdf_bytes IS NOT NULL ORDER BY created_at DESC, id DESC LIMIT 1",
                (rs, i) -> rs.getLong("id"), workspaceId);
        if (!latestIds.isEmpty()) {
            return getReportPdf(workspaceId, latestIds.get(0));
        }
        Map<String, Object> created = generateFreshPdfViaCore(workspaceId);
        long id = ((Number) created.get("id")).longValue();
        return getReportPdf(workspaceId, id);
    }

    // =========================================================================
    // 7. Billing, Tariffs (Пульс / Ритм / Горизонт) & Add-ons
    // =========================================================================
    public Map<String, Object> getBilling(long workspaceId) {
        return cached(workspaceId, "billing", () -> computeBilling(workspaceId));
    }

    private Map<String, Object> computeBilling(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        List<Map<String, Object>> orders = jdbc.query("""
                SELECT id, addon_code, addon_title, price_rub, status, created_at
                FROM saas.addon_orders
                WHERE workspace_id = ?
                ORDER BY created_at DESC
                LIMIT 20
                """, (rs, i) -> {
            Timestamp ts = rs.getTimestamp("created_at");
            String rawStatus = rs.getString("status");
            return mapOf(
                    "id", rs.getLong("id"),
                    "code", rs.getString("addon_code"),
                    "title", rs.getString("addon_title"),
                    "priceRub", rs.getInt("price_rub"),
                    "status", rawStatus,
                    "statusRu", translateOrderStatus(rawStatus),
                    "date", ts == null ? "—" : ts.toLocalDateTime().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
            );
        }, workspaceId);

        return mapOf(
                "workspace", workspaceToMap(ws),
                "plans", TariffCatalog.PLANS,
                "addons", TariffCatalog.ADDONS,
                "includedHelpers", TariffCatalog.INCLUDED_HELPERS,
                "testModeFreeUntil", TariffCatalog.TEST_MODE_FREE_UNTIL,
                "supportTelegramUrl", TariffCatalog.SUPPORT_TELEGRAM_URL,
                "supportTelegramHandle", TariffCatalog.SUPPORT_TELEGRAM_HANDLE,
                "orders", orders
        );
    }

    public Map<String, Object> switchTariff(long workspaceId, String tariffCode) {
        runInTx(() -> {
            jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
            TariffCatalog.TariffPlan plan = TariffCatalog.findExact(tariffCode);
            if (plan == null) {
                throw new IllegalArgumentException("Неизвестный тариф: " + tariffCode);
            }
            Integer extraComp = jdbc.queryForObject(
                    "SELECT COALESCE(extra_competitors_slots, 0) FROM saas.workspaces WHERE id = ?",
                    Integer.class, workspaceId);
            int maxComps = plan.competitorsLimit() + (extraComp == null ? 0 : extraComp);
            Timestamp paidUntil = Timestamp.from(Instant.now().plusSeconds(30L * 86400));
            jdbc.update("""
                    UPDATE saas.workspaces
                    SET tariff_code = ?, status = 'ACTIVE', auto_renew = true, paid_until = ?, updated_at = clock_timestamp()
                    WHERE id = ?
                    """, plan.code(), paidUntil, workspaceId);
            // Trim excess active competitors & services on downgrade so PDF and Cabinet stay consistent
            jdbc.update("""
                    UPDATE saas.tracked_salons SET is_active = FALSE
                    WHERE id IN (
                        SELECT id FROM saas.tracked_salons
                        WHERE workspace_id = ? AND role = 'COMPETITOR' AND is_active = TRUE
                        ORDER BY sort_order ASC, id ASC
                        OFFSET ?
                    )
                    """, workspaceId, maxComps);
            jdbc.update("""
                    UPDATE saas.tracked_services SET is_active = FALSE
                    WHERE id IN (
                        SELECT id FROM saas.tracked_services
                        WHERE workspace_id = ? AND is_active = TRUE
                        ORDER BY sort_order ASC, id ASC
                        OFFSET ?
                    )
                    """, workspaceId, plan.servicesLimit());
            jdbc.update("""
                    INSERT INTO saas.addon_orders (workspace_id, addon_code, addon_title, price_rub, status)
                    VALUES (?, ?, ?, ?, 'PAID')
                    """, workspaceId, "tariff_" + plan.code(), "Тариф «" + plan.nameRu() + "» (1 месяц)", plan.priceRubMonth());
            markRematchNeededInTx(workspaceId);
        });
        if (matchingClient != null) {
            matchingClient.requestRematch(workspaceId, false);
        }
        evictWorkspace(workspaceId);
        return getBilling(workspaceId);
    }

    @Transactional
    public Map<String, Object> cancelSubscription(long workspaceId) {
        jdbc.update("""
                UPDATE saas.workspaces
                SET auto_renew = false, status = 'CANCELLED_AT_PERIOD_END', updated_at = clock_timestamp()
                WHERE id = ?
                """, workspaceId);
        evictWorkspace(workspaceId);
        return getBilling(workspaceId);
    }

    @Transactional
    public Map<String, Object> orderAddon(long workspaceId, String addonCode) {
        return orderAddon(workspaceId, addonCode, null, null, null);
    }

    @Transactional
    public Map<String, Object> orderAddon(
            long workspaceId,
            String addonCode,
            String optionKey,
            Long targetCompanyId,
            String targetSalonName
    ) {
        TariffCatalog.AddonItem addon = TariffCatalog.findAddon(addonCode);
        if (addon == null) {
            throw new IllegalArgumentException("Неизвестная опция: " + addonCode);
        }
        int finalPrice = addon.priceRub();
        String finalTitle = addon.title();

        if (addon.options() != null && !addon.options().isEmpty()) {
            TariffCatalog.AddonOption opt = TariffCatalog.findAddonOption(addon, optionKey);
            if (opt == null) {
                throw new IllegalArgumentException("Неизвестный вариант опции: " + optionKey);
            }
            finalPrice = opt.priceRub();
            finalTitle = addon.title() + " — " + opt.label();
        }
        if (addon.requiresSalonPick()) {
            String resolvedSalon = null;
            if (targetCompanyId != null && targetCompanyId > 0) {
                List<String> names = jdbc.query(
                        "SELECT name FROM app.platform_companies WHERE id = ? LIMIT 1",
                        (rs, i) -> rs.getString("name"), targetCompanyId);
                if (!names.isEmpty()) resolvedSalon = names.get(0);
            }
            if ((resolvedSalon == null || resolvedSalon.isBlank()) && targetSalonName != null && !targetSalonName.isBlank()) {
                resolvedSalon = targetSalonName.trim();
            }
            if (resolvedSalon == null || resolvedSalon.isBlank()) {
                throw new IllegalArgumentException("Выберите салон, для которого нужно заказать проверку.");
            }
            finalTitle = addon.title() + " — «" + resolvedSalon + "»";
        }

        String status = addon.availableNow() ? "ACTIVE" : "PREORDER";
        jdbc.update("""
                INSERT INTO saas.addon_orders (workspace_id, addon_code, addon_title, price_rub, status)
                VALUES (?, ?, ?, ?, ?)
                """, workspaceId, addon.code(), finalTitle, finalPrice, status);
        if ("extra_competitor".equals(addon.code())) {
            int updated = jdbc.update(
                    "UPDATE saas.workspaces SET extra_competitors_slots = COALESCE(extra_competitors_slots, 0) + 1 WHERE id = ? AND COALESCE(extra_competitors_slots, 0) < 20",
                    workspaceId);
            if (updated == 0) {
                throw new IllegalArgumentException("Достигнут максимальный лимит дополнительных слотов конкурентов (+20)");
            }
        } else if ("extra_recipient".equals(addon.code())) {
            int updated = jdbc.update(
                    "UPDATE saas.workspaces SET extra_recipients_slots = COALESCE(extra_recipients_slots, 0) + 1 WHERE id = ? AND COALESCE(extra_recipients_slots, 0) < 10",
                    workspaceId);
            if (updated == 0) {
                throw new IllegalArgumentException("Достигнут максимальный лимит дополнительных получателей (+10)");
            }
        }
        evictWorkspace(workspaceId);
        return getBilling(workspaceId);
    }

    // =========================================================================
    // 8. Notifications (Telegram + MAX + WhatsApp) & FAQ
    // =========================================================================
    public Map<String, Object> getNotifications(long workspaceId) {
        return cached(workspaceId, "notifications", () -> computeNotifications(workspaceId));
    }

    private Map<String, Object> computeNotifications(long workspaceId) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        jdbc.update("INSERT INTO saas.notification_settings (workspace_id) VALUES (?) ON CONFLICT (workspace_id) DO NOTHING", workspaceId);
        Map<String, Object> settings = supportsNotifTimezone()
                ? jdbc.queryForObject("""
                        SELECT report_day_of_week, report_hour, COALESCE(timezone, 'Europe/Moscow') AS timezone,
                               alert_low_review, alert_price_shift,
                               alert_hr_event, alert_full_booking, channel_telegram, channel_max,
                               channel_whatsapp, COALESCE(max_account_ref, '') AS max_ref,
                               COALESCE(whatsapp_account_ref, '') AS wa_ref
                        FROM saas.notification_settings
                        WHERE workspace_id = ?
                        """, (rs, i) -> mapOf(
                        "reportDayOfWeek", rs.getInt("report_day_of_week"),
                        "reportHour", rs.getInt("report_hour"),
                        "timezone", rs.getString("timezone"),
                        "alertLowReview", rs.getBoolean("alert_low_review"),
                        "alertPriceShift", rs.getBoolean("alert_price_shift"),
                        "alertHrEvent", rs.getBoolean("alert_hr_event"),
                        "alertFullBooking", rs.getBoolean("alert_full_booking"),
                        "channelTelegram", rs.getBoolean("channel_telegram"),
                        "channelMax", rs.getBoolean("channel_max"),
                        "channelWhatsapp", rs.getBoolean("channel_whatsapp"),
                        "maxAccountRef", rs.getString("max_ref"),
                        "whatsappAccountRef", rs.getString("wa_ref")
                ), workspaceId)
                : jdbc.queryForObject("""
                        SELECT report_day_of_week, report_hour, alert_low_review, alert_price_shift,
                               alert_hr_event, alert_full_booking, channel_telegram, channel_max,
                               channel_whatsapp, COALESCE(max_account_ref, '') AS max_ref,
                               COALESCE(whatsapp_account_ref, '') AS wa_ref
                        FROM saas.notification_settings
                        WHERE workspace_id = ?
                        """, (rs, i) -> mapOf(
                        "reportDayOfWeek", rs.getInt("report_day_of_week"),
                        "reportHour", rs.getInt("report_hour"),
                        "timezone", "Europe/Moscow",
                        "alertLowReview", rs.getBoolean("alert_low_review"),
                        "alertPriceShift", rs.getBoolean("alert_price_shift"),
                        "alertHrEvent", rs.getBoolean("alert_hr_event"),
                        "alertFullBooking", rs.getBoolean("alert_full_booking"),
                        "channelTelegram", rs.getBoolean("channel_telegram"),
                        "channelMax", rs.getBoolean("channel_max"),
                        "channelWhatsapp", rs.getBoolean("channel_whatsapp"),
                        "maxAccountRef", rs.getString("max_ref"),
                        "whatsappAccountRef", rs.getString("wa_ref")
                ), workspaceId);

        List<Map<String, Object>> recipients = jdbc.query("""
                SELECT id, channel, recipient_ref, label
                FROM saas.workspace_recipients
                WHERE workspace_id = ? AND is_active = TRUE
                ORDER BY id ASC
                """, (rs, i) -> mapOf(
                "id", rs.getLong("id"),
                "channel", rs.getString("channel"),
                "recipientRef", rs.getString("recipient_ref"),
                "label", Optional.ofNullable(rs.getString("label")).orElse("")
        ), workspaceId);

        return mapOf(
                "settings", settings,
                "recipients", recipients,
                "recipientsLimit", 1 + ws.extraRecipientsSlots(),
                "realtimeAlertsAvailable", ws.plan().realtimeAlerts(),
                "planCapabilities", buildPlanCapabilities(ws.plan())
        );
    }

    @Transactional
    public Map<String, Object> saveNotifications(long workspaceId, Map<String, Object> body) {
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        boolean allowRealtime = ws.plan().realtimeAlerts();
        int dow = Math.max(1, Math.min(7, intOr(body.get("reportDayOfWeek"), 1)));
        int hour = Math.max(0, Math.min(23, intOr(body.get("reportHour"), 9)));
        String tz = strOr(body.get("timezone"), "Europe/Moscow");
        try {
            ZoneId.of(tz);
        } catch (Exception ignored) {
            tz = "Europe/Moscow";
        }
        if (supportsNotifTimezone()) {
            jdbc.update("""
                    INSERT INTO saas.notification_settings (
                        workspace_id, report_day_of_week, report_hour, timezone,
                        alert_low_review, alert_price_shift, alert_hr_event, alert_full_booking,
                        channel_telegram, channel_max, channel_whatsapp, max_account_ref, whatsapp_account_ref, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, clock_timestamp())
                    ON CONFLICT (workspace_id) DO UPDATE SET
                        report_day_of_week = EXCLUDED.report_day_of_week,
                        report_hour = EXCLUDED.report_hour,
                        timezone = EXCLUDED.timezone,
                        alert_low_review = EXCLUDED.alert_low_review,
                        alert_price_shift = EXCLUDED.alert_price_shift,
                        alert_hr_event = EXCLUDED.alert_hr_event,
                        alert_full_booking = EXCLUDED.alert_full_booking,
                        channel_telegram = EXCLUDED.channel_telegram,
                        channel_max = EXCLUDED.channel_max,
                        channel_whatsapp = EXCLUDED.channel_whatsapp,
                        max_account_ref = EXCLUDED.max_account_ref,
                        whatsapp_account_ref = EXCLUDED.whatsapp_account_ref,
                        updated_at = clock_timestamp()
                    """,
                    workspaceId, dow, hour, tz,
                    allowRealtime && boolOr(body.get("alertLowReview"), false),
                    allowRealtime && boolOr(body.get("alertPriceShift"), false),
                    allowRealtime && boolOr(body.get("alertHrEvent"), false),
                    allowRealtime && boolOr(body.get("alertFullBooking"), false),
                    true,
                    boolOr(body.get("channelMax"), false),
                    boolOr(body.get("channelWhatsapp"), false),
                    strOr(body.get("maxAccountRef"), ""),
                    strOr(body.get("whatsappAccountRef"), "")
            );
        } else {
            jdbc.update("""
                    INSERT INTO saas.notification_settings (
                        workspace_id, report_day_of_week, report_hour,
                        alert_low_review, alert_price_shift, alert_hr_event, alert_full_booking,
                        channel_telegram, channel_max, channel_whatsapp, max_account_ref, whatsapp_account_ref, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, clock_timestamp())
                    ON CONFLICT (workspace_id) DO UPDATE SET
                        report_day_of_week = EXCLUDED.report_day_of_week,
                        report_hour = EXCLUDED.report_hour,
                        alert_low_review = EXCLUDED.alert_low_review,
                        alert_price_shift = EXCLUDED.alert_price_shift,
                        alert_hr_event = EXCLUDED.alert_hr_event,
                        alert_full_booking = EXCLUDED.alert_full_booking,
                        channel_telegram = EXCLUDED.channel_telegram,
                        channel_max = EXCLUDED.channel_max,
                        channel_whatsapp = EXCLUDED.channel_whatsapp,
                        max_account_ref = EXCLUDED.max_account_ref,
                        whatsapp_account_ref = EXCLUDED.whatsapp_account_ref,
                        updated_at = clock_timestamp()
                    """,
                    workspaceId, dow, hour,
                    allowRealtime && boolOr(body.get("alertLowReview"), false),
                    allowRealtime && boolOr(body.get("alertPriceShift"), false),
                    allowRealtime && boolOr(body.get("alertHrEvent"), false),
                    allowRealtime && boolOr(body.get("alertFullBooking"), false),
                    true,
                    boolOr(body.get("channelMax"), false),
                    boolOr(body.get("channelWhatsapp"), false),
                    strOr(body.get("maxAccountRef"), ""),
                    strOr(body.get("whatsappAccountRef"), "")
            );
        }
        evictWorkspace(workspaceId);
        return getNotifications(workspaceId);
    }

    @Transactional
    public Map<String, Object> addRecipient(long workspaceId, String channel, String ref, String label) {
        jdbc.queryForObject("SELECT id FROM saas.workspaces WHERE id = ? FOR UPDATE", Long.class, workspaceId);
        WorkspaceCtx ws = loadWorkspace(workspaceId);
        String ch = (channel == null ? "TELEGRAM" : channel.trim().toUpperCase(Locale.ROOT));
        if (!List.of("TELEGRAM", "MAX", "WHATSAPP").contains(ch)) ch = "TELEGRAM";
        if (ref == null || ref.isBlank()) throw new IllegalArgumentException("Укажите контакт получателя");
        String trimmedRef = ref.trim();
        String trimmedLabel = label == null ? "" : label.trim();
        if (trimmedRef.length() > 160) throw new IllegalArgumentException("Контакт получателя слишком длинный (максимум 160 символов)");
        if (trimmedLabel.length() > 120) throw new IllegalArgumentException("Подпись получателя слишком длинная (максимум 120 символов)");
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM saas.workspace_recipients WHERE workspace_id = ? AND is_active = TRUE",
                Integer.class, workspaceId);
        int limit = 1 + ws.extraRecipientsSlots();
        if (cnt != null && cnt >= limit) {
            throw new IllegalArgumentException("Достигнут лимит получателей (" + limit + "). Добавьте опцию «+1 получатель» в разделе тарифов.");
        }
        jdbc.update("""
                INSERT INTO saas.workspace_recipients (workspace_id, channel, recipient_ref, label, is_active)
                VALUES (?, ?, ?, ?, true)
                ON CONFLICT (workspace_id, channel, recipient_ref) DO UPDATE SET is_active = true, label = EXCLUDED.label
                """, workspaceId, ch, trimmedRef, trimmedLabel);
        evictWorkspace(workspaceId);
        return getNotifications(workspaceId);
    }

    @Transactional
    public Map<String, Object> removeRecipient(long workspaceId, long recipientId) {
        jdbc.update("DELETE FROM saas.workspace_recipients WHERE id = ? AND workspace_id = ?", recipientId, workspaceId);
        evictWorkspace(workspaceId);
        return getNotifications(workspaceId);
    }

    public List<Map<String, Object>> getFaq() {
        return List.of(
                mapOf("q", "Как заменить конкурента в списке наблюдения?",
                        "a", "Откройте раздел «Конкуренты», нажмите «Заменить» рядом с любым салоном и выберите другой салон из ближайших или найдите его через поиск по всему городу. Ограничений на частоту замены нет.",
                        "actionSection", "competitors",
                        "actionLabel", "Перейти в «Конкуренты»"),
                mapOf("q", "Как изменить список отслеживаемых услуг?",
                        "a", "Перейдите в раздел «Цены и услуги», добавьте нужную услугу вашего салона и укажите соответствующие услуги у конкурентов. Количество услуг в сравнении зависит от вашего тарифа.",
                        "actionSection", "pricing",
                        "actionLabel", "Перейти в «Цены и услуги»"),
                mapOf("q", "Как добавить второго получателя отчётов?",
                        "a", "Подключите опцию «+1 получатель» в разделе «Дополнительные опции», после чего добавьте Telegram (или MAX) вашего управляющего в разделе «Уведомления».",
                        "actionSection", "notifications",
                        "actionLabel", "Перейти в «Уведомления»"),
                mapOf("q", "Как переключить тариф или отключить подписку?",
                        "a", "В разделе «Тариф и оплата» выберите нужный план («Пульс», «Ритм» или «Горизонт»). Отключить автопродление можно там же в 1 клик — доступ сохранится до конца оплаченного периода.",
                        "actionSection", "tariffs",
                        "actionLabel", "Перейти в «Тариф и оплата»"),
                mapOf("q", "Как рассчитывается процент загрузки и почему он отличается от вчерашнего?",
                        "a", "Пикси ежедневно проверяет открытые окна онлайн-записи и оценивает, какая доля рабочего дня у каждого мастера уже занята: 0% — все окна свободны, 100% — свободных окон нет. Выходные без смены всегда помечаются отдельно и не смешиваются с полной записью.",
                        "actionSection", "load",
                        "actionLabel", "Открыть «Загрузка салонов»"),
                mapOf("q", "Откуда Пикси берёт данные и безопасно ли это?",
                        "a", "Только из открытой онлайн-записи (YCLIENTS, DIKIDI) и публичных карточек Яндекс Карт и 2ГИС — ровно то, что видит обычный клиент. Личные данные клиентов не собираются и не хранятся.",
                        "actionSection", "summary",
                        "actionLabel", "Вернуться на «Сводку»")
        );
    }

    // =========================================================================
    // Internal DB helpers (7-day p90 load, profiles, reviews, booking status)
    // =========================================================================
    private List<Map<String, Object>> loadSevenDayMatrix(
            long targetId,
            List<Long> allIds,
            Map<Long, Map<String, Object>> profiles,
            int forecastDays,
            LocalDate snapshotCutoff
    ) {
        if (allIds.isEmpty()) return List.of();
        int safeDays = Math.max(3, Math.min(forecastDays, 14));
        String in = String.join(",", Collections.nCopies(allIds.size(), "?"));

        // Master capacities via 14-day WAVE_09 PERCENTILE_DISC(0.90)
        Map<Long, Integer> masterCap = new HashMap<>();
        jdbc.query("""
                WITH recent_w9 AS (
                    SELECT master_id, free_slots_count
                    FROM collect.slot_wave_snapshots
                    WHERE company_id IN (""" + in + """
                    ) AND capture_wave = 'WAVE_09'
                      AND day_status IN ('WORKING', 'FULLY_BOOKED')
                      AND free_slots_count IS NOT NULL AND free_slots_count > 0
                      AND captured_date >= CURRENT_DATE - 14
                )
                SELECT master_id,
                       PERCENTILE_DISC(0.90) WITHIN GROUP (ORDER BY free_slots_count) AS cap
                FROM recent_w9
                GROUP BY master_id
                """, rs -> {
            masterCap.put(rs.getLong("master_id"), Math.max(1, rs.getInt("cap")));
        }, allIds.toArray());

        // Latest WAVE_09 on or before plan's snapshotCutoff (fallback to latest available if no older snap exists)
        Object[] cutoffArgs = new Object[allIds.size() + 1];
        for (int i = 0; i < allIds.size(); i++) cutoffArgs[i] = allIds.get(i);
        cutoffArgs[allIds.size()] = java.sql.Date.valueOf(snapshotCutoff);
        LocalDate baseDate = jdbc.queryForObject("""
                SELECT COALESCE(
                    (SELECT MAX(captured_date)
                     FROM collect.slot_wave_snapshots
                     WHERE company_id IN (""" + in + ") AND capture_wave = 'WAVE_09' AND captured_date <= ?), " +
                    "(SELECT MAX(captured_date) FROM collect.slot_wave_snapshots WHERE company_id IN (" + in + ") AND capture_wave = 'WAVE_09'), " +
                    "CURRENT_DATE)",
                LocalDate.class, concatArgs(cutoffArgs, allIds.toArray()));
        if (baseDate == null) baseDate = snapshotCutoff;
        final LocalDate startDate = baseDate;
        final LocalDate endDate = startDate.plusDays(safeDays - 1L);

        Map<Long, Map<LocalDate, int[]>> agg = new HashMap<>(); // [freeSum, capSum, workingCnt, dayOffCnt]
        Object[] queryArgs = new Object[allIds.size() + 3];
        for (int i = 0; i < allIds.size(); i++) queryArgs[i] = allIds.get(i);
        queryArgs[allIds.size()] = java.sql.Date.valueOf(startDate);
        queryArgs[allIds.size() + 1] = java.sql.Date.valueOf(startDate);
        queryArgs[allIds.size() + 2] = java.sql.Date.valueOf(endDate);

        jdbc.query("""
                WITH latest AS (
                    SELECT company_id, MAX(captured_date) AS snap_dt
                    FROM collect.slot_wave_snapshots
                    WHERE company_id IN (""" + in + """
                    ) AND capture_wave = 'WAVE_09'
                      AND captured_date <= ?
                      AND captured_date >= CURRENT_DATE - 30
                    GROUP BY company_id
                )
                SELECT s.company_id, s.master_id, s.slot_date, s.day_status, s.free_slots_count
                FROM collect.slot_wave_snapshots s
                JOIN latest l ON l.company_id = s.company_id AND l.snap_dt = s.captured_date
                WHERE s.capture_wave = 'WAVE_09'
                  AND s.slot_date BETWEEN ? AND ?
                """, rs -> {
            long cid = rs.getLong("company_id");
            long mid = rs.getLong("master_id");
            LocalDate dt = rs.getDate("slot_date").toLocalDate();
            String st = rs.getString("day_status");
            Integer free = (Integer) rs.getObject("free_slots_count");
            int[] b = agg.computeIfAbsent(cid, k -> new HashMap<>())
                    .computeIfAbsent(dt, k -> new int[4]);
            if ("DAY_OFF".equals(st)) {
                b[3]++;
            } else {
                int f = free == null ? 0 : Math.max(0, free);
                int cap = Math.max(f, masterCap.getOrDefault(mid, Math.max(1, f)));
                b[0] += f;
                b[1] += cap;
                b[2]++;
            }
        }, queryArgs);

        List<Map<String, Object>> result = new ArrayList<>();
        for (long cid : allIds) {
            Map<LocalDate, int[]> byDate = agg.getOrDefault(cid, Map.of());
            List<Map<String, Object>> days = new ArrayList<>(safeDays);
            int loadSum = 0, loadCnt = 0;
            for (int i = 0; i < safeDays; i++) {
                LocalDate dt = startDate.plusDays(i);
                int[] b = byDate.get(dt);
                boolean dayOff = (b == null || (b[2] == 0 && b[3] > 0) || b[2] == 0);
                Integer freeSlots = null;
                Integer loadPct = null;
                boolean fullyBooked = false;
                String label;
                if (dayOff) {
                    label = "выходной";
                } else {
                    freeSlots = b[0];
                    int cap = Math.max(1, b[1]);
                    if (freeSlots == 0) {
                        loadPct = 100;
                        fullyBooked = true;
                        label = "мест нет";
                    } else {
                        loadPct = (int) Math.max(0, Math.min(100, Math.round((cap - freeSlots) * 100.0 / cap)));
                        label = formatSlotsRu(freeSlots) + " (" + loadPct + "%)";
                    }
                    loadSum += loadPct;
                    loadCnt++;
                }
                days.add(mapOf(
                        "date", dt.toString(),
                        "dateLabel", DOW_RU[dt.getDayOfWeek().getValue()] + " " + dt.format(DD_MM),
                        "dayOff", dayOff,
                        "fullyBooked", fullyBooked,
                        "freeSlots", freeSlots,
                        "loadPct", loadPct,
                        "label", label
                ));
            }
            Map<String, Object> prof = profiles.getOrDefault(cid, Map.of());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("companyId", cid);
            row.put("name", prof.getOrDefault("name", "Салон #" + cid));
            row.put("isTarget", cid == targetId);
            row.put("avgLoadPct", loadCnt > 0 ? (int) Math.round((double) loadSum / loadCnt) : null);
            row.put("days", days);
            result.add(row);
        }
        return result;
    }

    private Map<Long, Map<String, Object>> loadCompanyProfiles(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        String in = String.join(",", Collections.nCopies(ids.size(), "?"));
        Map<Long, Map<String, Object>> out = new HashMap<>();
        jdbc.query("""
                SELECT id, name, city, address, platform_code,
                       latitude, longitude, yandex_org_id, two_gis_branch_id,
                       yandex_rating, COALESCE(yandex_review_count, 0) AS yrev,
                       two_gis_rating, COALESCE(two_gis_review_count, 0) AS drev
                FROM app.platform_companies
                WHERE id IN (""" + in + ")", rs -> {
            long id = rs.getLong("id");
            String city = rs.getString("city");
            String yaOrgId = rs.getString("yandex_org_id");
            String dgBranchId = rs.getString("two_gis_branch_id");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("companyId", id);
            m.put("name", rs.getString("name"));
            m.put("city", city);
            m.put("address", formatAddressRu(city, rs.getString("address")));
            m.put("platform", rs.getString("platform_code"));
            m.put("latitude", getNullableDouble(rs, "latitude"));
            m.put("longitude", getNullableDouble(rs, "longitude"));
            m.put("yandexUrl", yaOrgId != null && !yaOrgId.isBlank() ? "https://yandex.ru/maps/org/" + yaOrgId.trim() + "/reviews/" : null);
            m.put("twoGisUrl", dgBranchId != null && !dgBranchId.isBlank() ? "https://2gis.ru/firm/" + dgBranchId.trim() + "/tab/reviews" : null);
            m.put("yandexRating", getNullableDouble(rs, "yandex_rating"));
            m.put("yandexReviews", rs.getInt("yrev"));
            m.put("twoGisRating", getNullableDouble(rs, "two_gis_rating"));
            m.put("twoGisReviews", rs.getInt("drev"));
            out.put(id, m);
        }, ids.toArray());
        return out;
    }

    private Map<Long, Double> loadPastAvgLoad(List<Long> ids, int historyDays, LocalDate cutoffDate) {
        if (ids.isEmpty()) return Map.of();
        String in = String.join(",", Collections.nCopies(ids.size(), "?"));
        Map<Long, Double> out = new HashMap<>();
        LocalDate fromDate = cutoffDate.minusDays(Math.max(7, historyDays));
        Object[] args = new Object[ids.size() + 2];
        for (int i = 0; i < ids.size(); i++) args[i] = ids.get(i);
        args[ids.size()] = java.sql.Date.valueOf(fromDate);
        args[ids.size() + 1] = java.sql.Date.valueOf(cutoffDate);
        jdbc.query("""
                SELECT company_id, AVG(load_pct) AS avg_l
                FROM collect.daily_master_load
                WHERE company_id IN (""" + in + """
                ) AND load_date BETWEEN ? AND ? AND load_pct IS NOT NULL
                GROUP BY company_id
                """, rs -> { out.put(rs.getLong("company_id"), rs.getDouble("avg_l")); }, args);
        return out;
    }

    private static Object[] concatArgs(Object[] a, Object[] b) {
        Object[] res = new Object[a.length + b.length];
        System.arraycopy(a, 0, res, 0, a.length);
        System.arraycopy(b, 0, res, a.length, b.length);
        return res;
    }

    private Map<Long, Integer> loadReviews90d(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        String in = String.join(",", Collections.nCopies(ids.size(), "?"));
        Map<Long, Integer> out = new HashMap<>();
        jdbc.query("""
                SELECT company_id, COUNT(*) AS cnt
                FROM collect.map_reviews
                WHERE company_id IN (""" + in + """
                ) AND published_at >= NOW() - INTERVAL '90 days'
                GROUP BY company_id
                """, rs -> { out.put(rs.getLong("company_id"), rs.getInt("cnt")); }, ids.toArray());
        return out;
    }

    private Map<Long, Integer> loadMastersCount(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        String in = String.join(",", Collections.nCopies(ids.size(), "?"));
        Map<Long, Integer> out = new HashMap<>();
        jdbc.query("""
                SELECT company_id, COUNT(*) AS cnt
                FROM collect.salon_masters
                WHERE company_id IN (""" + in + ") AND hr_status = 'ACTIVE' GROUP BY company_id",
                rs -> { out.put(rs.getLong("company_id"), rs.getInt("cnt")); }, ids.toArray());
        return out;
    }

    private Map<String, Object> loadBookingStatusForCompany(long companyId) {
        return loadBookingStatusBatch(List.of(companyId))
                .getOrDefault(companyId, mapOf("yandex", false, "twoGis", false, "human", "нет ни на Яндексе, ни в 2ГИС"));
    }

    private Map<Long, Map<String, Object>> loadBookingStatusBatch(List<Long> ids) {
        Map<Long, boolean[]> flags = new HashMap<>();
        for (long id : ids) flags.put(id, new boolean[2]);
        if (!ids.isEmpty()) {
            String in = String.join(",", Collections.nCopies(ids.size(), "?"));
            jdbc.query("""
                    SELECT company_id, source
                    FROM collect.salon_social_links
                    WHERE company_id IN (""" + in + ") AND is_active = TRUE AND link_type = 'booking_widget'", rs -> {
                long cid = rs.getLong("company_id");
                String src = Optional.ofNullable(rs.getString("source")).orElse("").toLowerCase(Locale.ROOT);
                boolean[] f = flags.get(cid);
                if (f != null) {
                    if (src.contains("yandex")) f[0] = true;
                    if (src.contains("2gis")) f[1] = true;
                }
            }, ids.toArray());
        }
        Map<Long, Map<String, Object>> out = new HashMap<>();
        for (var e : flags.entrySet()) {
            boolean ya = e.getValue()[0];
            boolean g2 = e.getValue()[1];
            String human = (ya && g2) ? "подключена на Яндексе и в 2ГИС"
                    : (ya ? "только на Яндексе (в 2ГИС нет)"
                    : (g2 ? "только в 2ГИС (на Яндексе нет)" : "нет ни на Яндексе, ни в 2ГИС"));
            out.put(e.getKey(), mapOf("yandex", ya, "twoGis", g2, "human", human));
        }
        return out;
    }

    private int[] loadMyWidgetGaps(long companyId) {
        int[] res = new int[2];
        jdbc.query("""
                SELECT COUNT(*) FILTER (WHERE COALESCE(has_real_photo, false) = false) AS no_photo,
                       COUNT(*) FILTER (WHERE COALESCE(zero_slots_streak_days, 0) >= 3) AS zero_3d
                FROM collect.salon_masters
                WHERE company_id = ? AND hr_status = 'ACTIVE'
                """, rs -> {
            res[0] = rs.getInt("no_photo");
            res[1] = rs.getInt("zero_3d");
        }, companyId);
        return res;
    }

    private Map<String, Object> computeReviewsGapUpward(long targetId, List<Long> compIds, Map<Long, Map<String, Object>> profiles) {
        Map<String, Object> my = profiles.getOrDefault(targetId, Map.of());
        int myYa = intOr(my.get("yandexReviews"), 0);
        int my2g = intOr(my.get("twoGisReviews"), 0);

        String yaMsg = "Лидер среди отслеживаемых конкурентов";
        int bestYa = Integer.MAX_VALUE;
        String yaName = null;
        String g2Msg = "Лидер среди отслеживаемых конкурентов";
        int best2g = Integer.MAX_VALUE;
        String g2Name = null;

        for (long cid : compIds) {
            Map<String, Object> cp = profiles.get(cid);
            if (cp == null) continue;
            int cy = intOr(cp.get("yandexReviews"), 0);
            if (cy > myYa && cy < bestYa) {
                bestYa = cy;
                yaName = String.valueOf(cp.get("name"));
            }
            int cg = intOr(cp.get("twoGisReviews"), 0);
            if (cg > my2g && cg < best2g) {
                best2g = cg;
                g2Name = String.valueOf(cp.get("name"));
            }
        }
        if (yaName != null) yaMsg = "+" + (bestYa - myYa) + " до «" + yaName + "» (" + bestYa + ")";
        if (g2Name != null) g2Msg = "+" + (best2g - my2g) + " до «" + g2Name + "» (" + best2g + ")";
        return mapOf("yandex", yaMsg, "twoGis", g2Msg);
    }

    private List<Map<String, Object>> loadRecentEvents(List<Long> compIds, Map<Long, Map<String, Object>> profiles) {
        if (compIds.isEmpty()) return List.of();
        List<Map<String, Object>> events = new ArrayList<>();
        String cIn = String.join(",", Collections.nCopies(compIds.size(), "?"));
        jdbc.query("""
                WITH closed AS (
                    SELECT company_id, service_id, price_min AS old_p, valid_to
                    FROM collect.service_price_history
                    WHERE company_id IN (""" + cIn + """
                    ) AND valid_to IS NOT NULL AND valid_to >= CURRENT_DATE - 30
                      AND price_min IS NOT NULL AND price_min > 0
                )
                SELECT cl.company_id, s.name AS raw_name, cl.old_p, s.price_min AS new_p, cl.valid_to
                FROM closed cl
                JOIN collect.salon_services s ON s.id = cl.service_id
                WHERE s.is_active = TRUE AND s.price_min IS NOT NULL AND s.price_min > 0
                  AND ABS(s.price_min - cl.old_p) >= 100
                ORDER BY cl.valid_to DESC
                LIMIT 5
                """, rs -> {
            long cid = rs.getLong("company_id");
            long oldP = Math.round(rs.getDouble("old_p"));
            long newP = Math.round(rs.getDouble("new_p"));
            String dir = newP > oldP ? "повышение цены" : "снижение цены";
            events.add(mapOf(
                    "type", "PRICE",
                    "date", rs.getDate("valid_to").toLocalDate().format(DD_MM),
                    "salon", profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid),
                    "text", dir + " на «" + rs.getString("raw_name") + "»: " + oldP + " → " + newP + " ₽"
            ));
        }, compIds.toArray());

        jdbc.query("""
                SELECT hr.detected_at::date AS dt, hr.company_id, hr.event_type,
                       STRING_AGG(DISTINCT COALESCE(NULLIF(TRIM(m.name), ''), 'Мастер'), ', ') AS names
                FROM collect.master_hr_events hr
                LEFT JOIN collect.salon_masters m ON m.id = hr.master_id
                WHERE hr.company_id IN (""" + cIn + """
                ) AND hr.detected_at >= NOW() - INTERVAL '14 days'
                  AND hr.event_type IN ('JOINED', 'FIRED')
                GROUP BY 1, 2, 3
                HAVING COUNT(*) BETWEEN 1 AND 3
                ORDER BY dt DESC
                LIMIT 5
                """, rs -> {
            long cid = rs.getLong("company_id");
            String ev = rs.getString("event_type");
            events.add(mapOf(
                    "type", "HR",
                    "date", rs.getDate("dt").toLocalDate().format(DD_MM),
                    "salon", profiles.getOrDefault(cid, Map.of()).getOrDefault("name", "Салон #" + cid),
                    "text", ("JOINED".equals(ev) ? "Новый мастер в записи: " : "Перестал(а) появляться в записи: ") + rs.getString("names")
            ));
        }, compIds.toArray());
        return events;
    }

    private String detectDominantCluster(long companyId) {
        return jdbc.query("""
                SELECT cluster_code FROM collect.salon_services
                WHERE company_id = ? AND is_active = TRUE AND cluster_code IS NOT NULL AND cluster_code <> 'OTHER'
                GROUP BY cluster_code ORDER BY COUNT(*) DESC LIMIT 1
                """, rs -> rs.next() ? rs.getString("cluster_code") : null, companyId);
    }

    private int lookupDistanceM(long srcId, long dstId) {
        Integer d = jdbc.query("""
                SELECT COALESCE(ROUND(distance_km * 1000), 0)::int AS dm
                FROM collect.salon_competitor_edges
                WHERE source_company_id = ? AND target_company_id = ? LIMIT 1
                """, rs -> rs.next() ? rs.getInt("dm") : null, srcId, dstId);
        return d == null ? 0 : d;
    }

    private Map<String, Object> workspaceToMap(WorkspaceCtx ws) {
        return mapOf(
                "workspaceId", ws.workspaceId(),
                "companyId", ws.companyId(),
                "name", ws.name(),
                "city", ws.city(),
                "tariffCode", ws.plan().code(),
                "tariffName", ws.plan().nameRu(),
                "tariffTagline", ws.plan().tagline(),
                "tariffPriceRub", ws.plan().priceRubMonth(),
                "mascotAsset", ws.plan().mascotAsset(),
                "competitorsLimit", ws.totalCompetitorsLimit(),
                "extraCompetitorsSlots", ws.extraCompetitorsSlots(),
                "extraRecipientsSlots", ws.extraRecipientsSlots(),
                "onboardingCompleted", ws.onboardingCompleted(),
                "status", ws.status(),
                "autoRenew", ws.autoRenew(),
                "paidUntil", LocalDateTime.ofInstant(ws.paidUntil(), ZoneId.systemDefault()).format(DD_MM_YYYY),
                "planCapabilities", buildPlanCapabilities(ws.plan())
        );
    }

    private static LocalDate computePlanSnapshotDate(TariffCatalog.TariffPlan plan) {
        LocalDate today = LocalDate.now();
        int step = Math.max(1, plan.refreshIntervalDays());
        if (step <= 1) return today;
        LocalDate anchor = LocalDate.of(2026, 1, 5);
        long daysSince = java.time.temporal.ChronoUnit.DAYS.between(anchor, today);
        if (daysSince <= 0) return today;
        long completedCycles = daysSince / step;
        return anchor.plusDays(completedCycles * step);
    }

    private static Map<String, Object> buildPlanCapabilities(TariffCatalog.TariffPlan plan) {
        LocalDate snapDate = computePlanSnapshotDate(plan);
        LocalDate nextDate = snapDate.plusDays(Math.max(1, plan.refreshIntervalDays()));
        boolean isLive = plan.refreshIntervalDays() <= 1;
        String cadenceLabel = isLive
                ? "Ежедневное обновление (живые данные)"
                : (plan.refreshIntervalDays() == 7 ? "Обновление раз в неделю" : "Обновление раз в 2 недели");
        return mapOf(
                "code", plan.code(),
                "nameRu", plan.nameRu(),
                "refreshIntervalDays", plan.refreshIntervalDays(),
                "snapshotDate", snapDate.toString(),
                "snapshotDateLabel", snapDate.format(DD_MM),
                "nextUpdateDate", nextDate.toString(),
                "nextUpdateDateLabel", nextDate.format(DD_MM),
                "isLiveDaily", isLive,
                "cadenceLabel", cadenceLabel,
                "historyDays", plan.historyDays(),
                "forecastDays", plan.forecastDays(),
                "servicesLimit", plan.servicesLimit(),
                "realtimeAlerts", plan.realtimeAlerts(),
                "csvExportEnabled", plan.csvExportEnabled()
        );
    }

    private static String formatSlotsRu(int n) {
        int a = Math.abs(n), m100 = a % 100, m10 = a % 10;
        if (m100 >= 11 && m100 <= 14) return n + " окон";
        if (m10 == 1) return n + " окно";
        if (m10 >= 2 && m10 <= 4) return n + " окна";
        return n + " окон";
    }

    private static String formatDistM(int m) {
        if (m <= 0) return "—";
        if (m < 1000) return m + " м";
        return String.format(Locale.forLanguageTag("ru-RU"), "%.1f км", m / 1000.0);
    }

    private static Integer haversineMeters(Double lat1, Double lon1, Double lat2, Double lon2) {
        if (lat1 == null || lon1 == null || lat2 == null || lon2 == null) return null;
        if (lat1 == 0.0 && lon1 == 0.0 || lat2 == 0.0 && lon2 == 0.0) return null;
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return (int) Math.round(r * c);
    }

    private static String formatAddressRu(String city, String raw) {
        if (raw == null || raw.isBlank()) return "—";
        String s = raw.trim();
        // Strip leading country/region/city prefix if present
        s = s.replaceFirst("(?iu)^Россия,\\s*", "");
        if (city != null && !city.isBlank()) {
            String escCity = java.util.regex.Pattern.quote(city.trim());
            s = s.replaceFirst("(?iu)^(?:г\\.?\\s*)?" + escCity + "\\s*,\\s*", "");
        }
        // Standardize street abbreviations
        s = s.replaceAll("(?iu)\\bулица\\b", "ул.")
             .replaceAll("(?iu)\\bпроспект\\b", "пр-т")
             .replaceAll("(?iu)\\bбульвар\\b", "б-р")
             .replaceAll("(?iu)\\bпереулок\\b", "пер.")
             .replaceAll("\\s{2,}", " ")
             .trim();
        return s.isEmpty() ? "—" : s;
    }

    private static String translateOrderStatus(String raw) {
        if (raw == null) return "Оформлено";
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "PAID" -> "Оплачено";
            case "ACTIVE" -> "Активно";
            case "PREORDER" -> "Оформлено";
            case "CANCELLED" -> "Отменено";
            default -> raw;
        };
    }

    private static String cleanTitle(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("\\s*\\([^)]*\\)", "").trim();
    }

    private static double median(List<Double> list) {
        List<Double> s = new ArrayList<>(list);
        Collections.sort(s);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2.0;
    }

    private static Double getNullableDouble(ResultSet rs, String col) throws SQLException {
        Object o = rs.getObject(col);
        return o == null ? null : ((Number) o).doubleValue();
    }

    private static int intOr(Object o, int def) {
        return o instanceof Number n ? n.intValue() : def;
    }

    private static boolean boolOr(Object o, boolean def) {
        return o instanceof Boolean b ? b : def;
    }

    private static String strOr(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }
}
