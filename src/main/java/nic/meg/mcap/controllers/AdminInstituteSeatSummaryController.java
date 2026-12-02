package nic.meg.mcap.controllers;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;
import nic.meg.mcap.repositories.InstituteRepository;
import nic.meg.mcap.repositories.SeatAllotmentRepository;
import nic.meg.mcap.repositories.SeatAllotmentRepository.DepartmentAcceptedBreakdownProjection;

/**
 * "Accepted Seats by Institute" — a system-wide list of how many ACCEPTED
 * seats each institute currently holds, drilling down (per institute) into a
 * department-wise breakdown. Two separate endpoints, one per page:
 *   - /admin/api/institute-seat-summary            (the list page)
 *   - /admin/api/institute-seat-summary/{id}       (one institute's detail page)
 */
@RestController
@RequestMapping("/admin/api/institute-seat-summary")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminInstituteSeatSummaryController {

    private final SeatAllotmentRepository seatAllotmentRepository;
    private final InstituteRepository instituteRepository;

    @GetMapping
    @ResponseBody
    public ResponseEntity<?> getSummary() {
        var rows = seatAllotmentRepository.getAcceptedSeatCountsByInstitute();

        long total = rows.stream().mapToLong(r -> r.getAcceptedCount() == null ? 0 : r.getAcceptedCount()).sum();

        List<Map<String, Object>> institutes = rows.stream()
                .map(r -> Map.<String, Object>of(
                        "instituteId", r.getInstituteId(),
                        "instituteName", r.getInstituteName(),
                        "acceptedCount", r.getAcceptedCount() == null ? 0L : r.getAcceptedCount()))
                .collect(Collectors.toList());

        return ResponseEntity.ok(Map.of(
                "totalAcceptedSeats", total,
                "institutes", institutes
        ));
    }

    @GetMapping("/{instituteId}")
    @ResponseBody
    public ResponseEntity<?> getDepartmentBreakdown(@PathVariable Short instituteId) {
        var institute = instituteRepository.findById(instituteId).orElse(null);
        if (institute == null) {
            return ResponseEntity.status(404).body(Map.of("message", "Institute not found."));
        }

        List<DepartmentAcceptedBreakdownProjection> rows =
                seatAllotmentRepository.getAcceptedSeatCountsByDepartment(instituteId);

        // Group the flat programme+shift rows under their department, and
        // total each department, so the page can render one section per
        // department with its programmes nested underneath.
        Map<Short, List<DepartmentAcceptedBreakdownProjection>> byDepartment = rows.stream()
                .collect(Collectors.groupingBy(DepartmentAcceptedBreakdownProjection::getDepartmentId,
                        java.util.LinkedHashMap::new, Collectors.toList()));

        List<Map<String, Object>> departments = byDepartment.entrySet().stream()
                .map(entry -> {
                    List<DepartmentAcceptedBreakdownProjection> deptRows = entry.getValue();
                    long deptTotal = deptRows.stream().mapToLong(r -> r.getAcceptedCount() == null ? 0 : r.getAcceptedCount()).sum();
                    List<Map<String, Object>> programmes = deptRows.stream()
                            .map(r -> Map.<String, Object>of(
                                    "programmeName", r.getProgrammeName(),
                                    "shift", r.getShift(),
                                    "acceptedCount", r.getAcceptedCount() == null ? 0L : r.getAcceptedCount()))
                            .collect(Collectors.toList());
                    return Map.<String, Object>of(
                            "departmentName", deptRows.get(0).getDepartmentName(),
                            "acceptedCount", deptTotal,
                            "programmes", programmes);
                })
                .sorted((a, b) -> ((String) a.get("departmentName")).compareToIgnoreCase((String) b.get("departmentName")))
                .collect(Collectors.toList());

        long instituteTotal = departments.stream().mapToLong(d -> (Long) d.get("acceptedCount")).sum();

        return ResponseEntity.ok(Map.of(
                "instituteId", instituteId,
                "instituteName", institute.getInstituteName(),
                "totalAcceptedSeats", instituteTotal,
                "departments", departments
        ));
    }
}