package nic.meg.mcap.controllers;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;
import nic.meg.mcap.repositories.ApplicationRepository;
import nic.meg.mcap.repositories.ApplicationRepository.AdmissionBreakdownProjection;

/**
 * Powers the "Admission Analytics" section of the admin dashboard: an
 * overview of every SUBMITTED application's pool (REGULAR/LATE), route
 * (CUET/Non-CUET), and current allotment outcome (ACCEPTED, still PENDING,
 * SLIDE_UP, self/institute REJECTED, UNATTENDED, or NOT_ALLOTTED at all) —
 * plus per-category drill-down (JSON, capped for the modal) and full CSV
 * export for the same category. Both the modal and the CSV are backed by the
 * exact same query (ApplicationRepository.getAdmissionBreakdown), so they can
 * never disagree with each other or with the overview counts.
 */
@RestController
@RequestMapping("/admin/api/admission-analytics")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminAdmissionAnalyticsController {

    private static final int MODAL_ROW_CAP = 500;

    private static final List<String> VALID_CATEGORIES = List.of(
            "ALL", "REGULAR", "LATE", "CUET", "NON_CUET", "ACCEPTED", "PENDING",
            "SLIDE_UP_PENDING", "SELF_REJECTED", "INSTITUTE_REJECTED", "UNATTENDED",
            "NOT_ALLOTTED", "MANUAL_ACCEPTED", "EVER_SLIDE_UP");

    private final ApplicationRepository applicationRepository;

    @GetMapping("/overview")
    @ResponseBody
    public ResponseEntity<?> getOverview() {
        var overview = applicationRepository.getAdmissionOverview();

        long totalSubmitted = nz(overview.getTotalSubmitted());
        long accepted = nz(overview.getAcceptedCount());
        long totalSeats = nz(overview.getTotalSeats());

        return ResponseEntity.ok(Map.ofEntries(
                Map.entry("totalSubmitted", totalSubmitted),
                Map.entry("regularCount", nz(overview.getRegularCount())),
                Map.entry("lateCount", nz(overview.getLateCount())),
                Map.entry("cuetCount", nz(overview.getCuetCount())),
                Map.entry("nonCuetCount", nz(overview.getNonCuetCount())),
                Map.entry("acceptedCount", accepted),
                Map.entry("pendingCount", nz(overview.getPendingCount())),
                Map.entry("slideUpPendingCount", nz(overview.getSlideUpPendingCount())),
                Map.entry("selfRejectedCount", nz(overview.getSelfRejectedCount())),
                Map.entry("instituteRejectedCount", nz(overview.getInstituteRejectedCount())),
                Map.entry("unattendedCount", nz(overview.getUnattendedCount())),
                Map.entry("notAllottedCount", nz(overview.getNotAllottedCount())),
                Map.entry("manualAcceptedCount", nz(overview.getManualAcceptedCount())),
                Map.entry("everSlideUpCount", nz(overview.getEverSlideUpCount())),
                Map.entry("totalSeats", totalSeats),
                Map.entry("vacantSeats", Math.max(0, totalSeats - accepted))
        ));
    }

    @GetMapping("/breakdown")
    @ResponseBody
    public ResponseEntity<?> getBreakdown(@RequestParam String category) {
        String normalized = category == null ? "" : category.trim().toUpperCase();
        if (!VALID_CATEGORIES.contains(normalized)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Unknown category: " + category));
        }

        List<AdmissionBreakdownProjection> rows = applicationRepository.getAdmissionBreakdown(normalized);

        boolean truncated = rows.size() > MODAL_ROW_CAP;
        List<Map<String, Object>> preview = rows.stream()
                .limit(MODAL_ROW_CAP)
                .map(this::toMap)
                .collect(Collectors.toList());

        return ResponseEntity.ok(Map.of(
                "category", normalized,
                "totalCount", rows.size(),
                "truncated", truncated,
                "rows", preview
        ));
    }

    @GetMapping("/breakdown/csv")
    public ResponseEntity<String> downloadBreakdownCsv(@RequestParam String category) {
        String normalized = category == null ? "" : category.trim().toUpperCase();
        if (!VALID_CATEGORIES.contains(normalized)) {
            return ResponseEntity.badRequest().body("Unknown category: " + category);
        }

        List<AdmissionBreakdownProjection> rows = applicationRepository.getAdmissionBreakdown(normalized);

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("Application No,Applicant No,Full Name,Phone Number,Pool,Route,Allotment Status,Allotment Source,Institute,Programme,Shift");
        for (AdmissionBreakdownProjection r : rows) {
            pw.println(String.join(",",
                    csv(r.getApplicationNo()), csv(r.getApplicantNo()), csv(r.getFullName()),
                    csv(r.getPhoneNumber()), csv(r.getApplicantPool()), csv(r.getApplicantType()),
                    csv(r.getAllotmentStatus()), csv(r.getAllotmentSource()), csv(r.getInstituteName()),
                    csv(r.getProgrammeName()), csv(r.getShift())));
        }

        String filename = "admission-analytics-" + normalized.toLowerCase() + ".csv";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(sw.toString());
    }

    private Map<String, Object> toMap(AdmissionBreakdownProjection r) {
        return Map.ofEntries(
                Map.entry("applicationNo", nzs(r.getApplicationNo())),
                Map.entry("applicantNo", nzs(r.getApplicantNo())),
                Map.entry("fullName", nzs(r.getFullName())),
                Map.entry("phoneNumber", nzs(r.getPhoneNumber())),
                Map.entry("applicantPool", nzs(r.getApplicantPool())),
                Map.entry("applicantType", nzs(r.getApplicantType())),
                Map.entry("allotmentStatus", nzs(r.getAllotmentStatus())),
                Map.entry("allotmentSource", nzs(r.getAllotmentSource())),
                Map.entry("instituteName", nzs(r.getInstituteName())),
                Map.entry("programmeName", nzs(r.getProgrammeName())),
                Map.entry("shift", nzs(r.getShift()))
        );
    }

    private long nz(Long v) {
        return v == null ? 0L : v;
    }

    private String nzs(String v) {
        return v == null ? "" : v;
    }

    private String csv(String value) {
        if (value == null) return "";
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}