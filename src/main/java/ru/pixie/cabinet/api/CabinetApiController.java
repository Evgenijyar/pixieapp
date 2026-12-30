package ru.pixie.cabinet.api;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import ru.pixie.cabinet.security.CabinetPrincipal;
import ru.pixie.cabinet.service.CabinetAnalyticsService;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/cabinet")
public class CabinetApiController {

    public record ReplaceCompRequest(long newCompanyId) {}
    public record AddCompRequest(long companyId) {}
    public record SaveServicesRequest(List<String> canonicalCodes) {}
    public record SaveServiceMatchRequest(long ownServiceId, long compCompanyId, Long compServiceId) {}
    public record SavePricingRowRequest(long ownServiceId, Map<Long, Long> competitorPairs) {}
    public record SuggestMatchesRequest(long ownServiceId) {}
    public record SwitchTariffRequest(String tariffCode) {}
    public record OrderAddonRequest(String addonCode, String optionKey, Long targetCompanyId, String targetSalonName) {}
    public record AddRecipientRequest(String channel, String recipientRef, String label) {}

    private final CabinetAnalyticsService analytics;

    public CabinetApiController(CabinetAnalyticsService analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.getSummary(p.workspaceId());
    }

    @GetMapping("/load")
    public Map<String, Object> loadMatrix(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.getLoadMatrix(p.workspaceId());
    }

    @GetMapping("/competitors")
    public Map<String, Object> competitors(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.getCompetitors(p.workspaceId());
    }

    @GetMapping("/competitors/search")
    public List<Map<String, Object>> searchCompetitors(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestParam("q") String q
    ) {
        return analytics.searchCompetitorsInCity(p.workspaceId(), q);
    }

    @PostMapping("/competitors/{oldId}/replace")
    public ResponseEntity<?> replaceCompetitor(
            @AuthenticationPrincipal CabinetPrincipal p,
            @PathVariable("oldId") long oldId,
            @RequestBody(required = false) ReplaceCompRequest req
    ) {
        if (req == null || req.newCompanyId() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Укажите нового конкурента"));
        }
        try {
            return ResponseEntity.ok(analytics.replaceCompetitor(p.workspaceId(), oldId, req.newCompanyId()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/competitors")
    public ResponseEntity<?> addCompetitor(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody(required = false) AddCompRequest req
    ) {
        if (req == null || req.companyId() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Укажите салон для добавления"));
        }
        try {
            return ResponseEntity.ok(analytics.addCompetitor(p.workspaceId(), req.companyId()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/competitors/{companyId}")
    public Map<String, Object> removeCompetitor(
            @AuthenticationPrincipal CabinetPrincipal p,
            @PathVariable("companyId") long companyId
    ) {
        return analytics.removeCompetitor(p.workspaceId(), companyId);
    }

    @GetMapping("/pricing")
    public Map<String, Object> pricing(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.getPricing(p.workspaceId());
    }

    @PostMapping("/pricing/rows")
    public ResponseEntity<?> savePricingRow(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody SavePricingRowRequest req
    ) {
        if (req == null || req.ownServiceId() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Выберите услугу вашего салона"));
        }
        try {
            return ResponseEntity.ok(analytics.saveServiceComparisonRow(
                    p.workspaceId(), req.ownServiceId(), req.competitorPairs()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/pricing/rows/{ownServiceId}")
    public Map<String, Object> removePricingRow(
            @AuthenticationPrincipal CabinetPrincipal p,
            @PathVariable("ownServiceId") long ownServiceId
    ) {
        return analytics.removeServiceComparisonRow(p.workspaceId(), ownServiceId);
    }

    @PostMapping("/pricing/suggest")
    public Map<String, Long> suggestMatches(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody SuggestMatchesRequest req
    ) {
        if (req == null || req.ownServiceId() <= 0) return Map.of();
        return analytics.suggestCompetitorMatches(p.workspaceId(), req.ownServiceId());
    }

    @GetMapping("/reports/latest/pdf")
    public ResponseEntity<byte[]> downloadLatestReport(@AuthenticationPrincipal CabinetPrincipal p) {
        Map<String, Object> rec = analytics.getOrGenerateLatestReportPdf(p.workspaceId());
        if (rec == null || rec.get("bytes") == null) {
            return ResponseEntity.notFound().build();
        }
        String fileName = String.valueOf(rec.get("fileName"));
        byte[] bytes = (byte[]) rec.get("bytes");
        ContentDisposition cd = ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .body(bytes);
    }

    @GetMapping("/pricing/matching")
    public Map<String, Object> serviceMatching(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.getServiceMatchingMatrix(p.workspaceId());
    }

    @PutMapping("/pricing/matching")
    public ResponseEntity<?> saveServiceMatch(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody SaveServiceMatchRequest req
    ) {
        if (req == null || req.ownServiceId() <= 0 || req.compCompanyId() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Укажите услугу и конкурента"));
        }
        try {
            return ResponseEntity.ok(analytics.saveServiceMatch(
                    p.workspaceId(), req.ownServiceId(), req.compCompanyId(), req.compServiceId()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping(value = "/export/pricing.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<?> exportPricingCsv(@AuthenticationPrincipal CabinetPrincipal p) {
        try {
            String csv = analytics.exportPricingCsv(p.workspaceId());
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"pixie-pricing.csv\"")
                    .body(csv);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_JSON).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping(value = "/export/load.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<?> exportLoadCsv(@AuthenticationPrincipal CabinetPrincipal p) {
        try {
            String csv = analytics.exportLoadCsv(p.workspaceId());
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"pixie-load.csv\"")
                    .body(csv);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_JSON).body(Map.of("error", e.getMessage()));
        }
    }

    @PutMapping("/services")
    public ResponseEntity<?> saveServices(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody(required = false) SaveServicesRequest req
    ) {
        if (req == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Выберите хотя бы одну услугу для отслеживания"));
        }
        try {
            return ResponseEntity.ok(analytics.saveTrackedServices(p.workspaceId(), req.canonicalCodes()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/team-reviews")
    public Map<String, Object> teamAndReviews(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestParam(value = "unansweredOnly", defaultValue = "false") boolean unansweredOnly
    ) {
        return analytics.getTeamAndReviews(p.workspaceId(), unansweredOnly);
    }

    @GetMapping("/reports")
    public List<Map<String, Object>> reports(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.listReports(p.workspaceId());
    }

    @PostMapping("/reports/generate")
    public ResponseEntity<?> generateReport(@AuthenticationPrincipal CabinetPrincipal p) {
        try {
            return ResponseEntity.ok(analytics.generateFreshPdfViaCore(p.workspaceId()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(502).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/reports/{id}/pdf")
    public ResponseEntity<byte[]> downloadReport(
            @AuthenticationPrincipal CabinetPrincipal p,
            @PathVariable("id") long id
    ) {
        Map<String, Object> rec = analytics.getReportPdf(p.workspaceId(), id);
        if (rec == null || rec.get("bytes") == null) {
            return ResponseEntity.notFound().build();
        }
        String fileName = String.valueOf(rec.get("fileName"));
        byte[] bytes = (byte[]) rec.get("bytes");
        ContentDisposition cd = ContentDisposition.inline().filename(fileName, StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .body(bytes);
    }

    @GetMapping("/billing")
    public Map<String, Object> billing(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.getBilling(p.workspaceId());
    }

    @PostMapping("/billing/tariff")
    public ResponseEntity<?> switchTariff(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody(required = false) SwitchTariffRequest req
    ) {
        if (req == null || req.tariffCode() == null || req.tariffCode().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Укажите код тарифа"));
        }
        try {
            return ResponseEntity.ok(analytics.switchTariff(p.workspaceId(), req.tariffCode()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/billing/cancel")
    public Map<String, Object> cancelSubscription(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.cancelSubscription(p.workspaceId());
    }

    @PostMapping("/billing/addon")
    public ResponseEntity<?> orderAddon(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody OrderAddonRequest req
    ) {
        try {
            return ResponseEntity.ok(analytics.orderAddon(
                    p.workspaceId(),
                    req != null ? req.addonCode() : null,
                    req != null ? req.optionKey() : null,
                    req != null ? req.targetCompanyId() : null,
                    req != null ? req.targetSalonName() : null
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/notifications")
    public Map<String, Object> notifications(@AuthenticationPrincipal CabinetPrincipal p) {
        return analytics.getNotifications(p.workspaceId());
    }

    @PutMapping("/notifications")
    public Map<String, Object> saveNotifications(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody Map<String, Object> body
    ) {
        return analytics.saveNotifications(p.workspaceId(), body);
    }

    @PostMapping("/recipients")
    public ResponseEntity<?> addRecipient(
            @AuthenticationPrincipal CabinetPrincipal p,
            @RequestBody(required = false) AddRecipientRequest req
    ) {
        if (req == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Укажите получателя"));
        }
        try {
            return ResponseEntity.ok(analytics.addRecipient(p.workspaceId(), req.channel(), req.recipientRef(), req.label()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/recipients/{id}")
    public Map<String, Object> removeRecipient(
            @AuthenticationPrincipal CabinetPrincipal p,
            @PathVariable("id") long id
    ) {
        return analytics.removeRecipient(p.workspaceId(), id);
    }

    @GetMapping("/faq")
    public List<Map<String, Object>> faq() {
        return analytics.getFaq();
    }
}
