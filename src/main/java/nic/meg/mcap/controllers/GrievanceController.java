
package nic.meg.mcap.controllers;

import jakarta.persistence.EntityNotFoundException;
import nic.meg.mcap.entities.Grievance;
import nic.meg.mcap.entities.GrievanceCategory;
import nic.meg.mcap.entities.Institute;
import nic.meg.mcap.entities.Role;
import nic.meg.mcap.repositories.GrievanceCategoryRepository;
import nic.meg.mcap.repositories.GrievanceRepository;
import nic.meg.mcap.repositories.RoleRepository;
import nic.meg.mcap.services.InstituteService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Controller
public class GrievanceController {

    private static final Logger logger =
            LoggerFactory.getLogger(GrievanceController.class);

    private static final int MAX_MESSAGE_LENGTH = 800;
    private static final int MAX_MESSAGE_WORDS = 120;

    @Autowired
    private GrievanceRepository grievanceRepository;

    @Autowired
    private GrievanceCategoryRepository categoryRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private InstituteService instituteService;

    // Expose grievance categories to applicants.
    @GetMapping("/applicants/grievances/categories")
    @ResponseBody
    @PreAuthorize("hasRole('APPLICANT')")
    public ResponseEntity<?> getCategories() {
        try {
            List<Map<String, Object>> list = categoryRepository.findAll().stream()
                    .map(c -> Map.<String, Object>of(
                            "code", c.getCode(),
                            "name", c.getName(),
                            "requiresInstitute", c.isRequiresInstitute()
                    ))
                    .toList();

            return ResponseEntity.ok(list);

        } catch (Exception e) {
            logger.error("Failed to retrieve grievance categories", e);
            return ResponseEntity.internalServerError().build();
        }
    }

    // Applicant submits a grievance.
    @PostMapping("/applicants/grievances/submit")
    @ResponseBody
    @PreAuthorize("hasRole('APPLICANT')")
    public ResponseEntity<?> submit(
            @RequestBody(required = false) Map<String, Object> payload,
            Authentication auth) {

        if (payload == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Invalid request."));
        }

        Object categoryValue = payload.get("categoryCode");
        Object messageValue = payload.get("message");
        Object instituteRaw = payload.get("instituteId");

        if (!(categoryValue instanceof String categoryCode)
                || categoryCode.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Category is required."));
        }

        if (!(messageValue instanceof String message)) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Message is required."));
        }

        categoryCode = categoryCode.trim();
        message = message.trim();

        if (message.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Message is required."));
        }

        if (message.length() > MAX_MESSAGE_LENGTH) {
            return ResponseEntity.badRequest()
                    .body(Map.of(
                            "error",
                            "Message must not exceed "
                                    + MAX_MESSAGE_LENGTH + " characters."
                    ));
        }

        int wordCount = message.split("\\s+").length;

        if (wordCount > MAX_MESSAGE_WORDS) {
            return ResponseEntity.badRequest()
                    .body(Map.of(
                            "error",
                            "Message must not exceed "
                                    + MAX_MESSAGE_WORDS + " words."
                    ));
        }

        try {
            // Fetch category from the database.
            GrievanceCategory category = categoryRepository.findByCode(categoryCode)
                    .orElseThrow(() ->
                            new IllegalArgumentException("Invalid category code."));

            Grievance grievance = new Grievance();
            grievance.setCategory(category);
            grievance.setMessage(message);
            grievance.setSubmittedBy(auth.getName());
            grievance.setSubmittedAt(LocalDateTime.now());
            grievance.setStatus("OPEN");

            // Assign the concerned role using the category configuration.
            Role role = roleRepository.findById(category.getConcernedRoleId())
                    .orElseThrow(() ->
                            new EntityNotFoundException(
                                    "Role not found: " + category.getConcernedRoleId()
                            ));

            grievance.setConcernedRole(role);

            // Attach institute only when required by the selected category.
            if (category.isRequiresInstitute()) {

                if (instituteRaw == null
                        || String.valueOf(instituteRaw).isBlank()) {
                    return ResponseEntity.badRequest()
                            .body(Map.of(
                                    "error",
                                    "Please select the concerned institute."
                            ));
                }

                final Short instituteId;

                try {
                    instituteId = Short.valueOf(String.valueOf(instituteRaw));
                } catch (NumberFormatException e) {
                    return ResponseEntity.badRequest()
                            .body(Map.of("error", "Invalid institute selection."));
                }

                if (instituteId <= 0) {
                    return ResponseEntity.badRequest()
                            .body(Map.of("error", "Invalid institute selection."));
                }

                Institute institute = instituteService.findById(instituteId);
                grievance.setConcernedInstitute(institute);
            }

            // Generate a unique ticket code using the database sequence.
            int year = LocalDateTime.now().getYear();
            long sequenceNumber = grievanceRepository.getNextTicketSequence();

            grievance.setTicketCode(
                    "GRV-" + year + "-" + sequenceNumber
            );

            grievanceRepository.save(grievance);

            return ResponseEntity.ok(Map.of(
                    "message", "Grievance submitted successfully.",
                    "ticketCode", grievance.getTicketCode()
            ));

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", e.getMessage()));

        } catch (Exception e) {
            logger.error("Failed to submit grievance for user {}",
                    auth != null ? auth.getName() : "unknown", e);

            return ResponseEntity.internalServerError()
                    .body(Map.of(
                            "error",
                            "Failed to submit grievance. Please try again."
                    ));
        }
    }

    // Applicant: view their grievances.
    @GetMapping("/applicants/fragments/my-grievances")
    @PreAuthorize("hasRole('APPLICANT')")
    public String myGrievances(Authentication auth, Model model) {

        List<Grievance> grievances =
                grievanceRepository.findBySubmittedByOrderBySubmittedAtDesc(
                        auth.getName()
                );

        model.addAttribute("grievances", grievances);

        return "grievances/my-grievances";
    }

    // Grievance list page for staff.
    @GetMapping("/grievances/view")
    @PreAuthorize("hasAnyRole('CONTROLLER','INSTITUTE','ADMIN', 'DEPT ADMIN')")
    public String viewGrievances(Authentication auth, Model model) {
        try {
            List<Grievance> grievances;

            boolean isInstitute = auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("ROLE_INSTITUTE"));

            boolean isAdmin = auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));

            boolean isDeptAdmin = auth.getAuthorities().stream()
                    .anyMatch(a ->
                            a.getAuthority().equals("ROLE_DEPT ADMIN")
                                    || a.getAuthority().equals("ROLE_DEPT_ADMIN")
                    );

            if (isInstitute) {
                Short instituteId = getInstituteIdForUser(auth.getName());
                grievances = grievanceRepository.findByRoleAndInstitute(
                        "3", instituteId
                );

            } else if (isAdmin) {
                grievances =
                        grievanceRepository.findByConcernedRoleRoleIdOrderBySubmittedAtDesc(
                                "4"
                        );

            } else if (isDeptAdmin) {
                grievances =
                        grievanceRepository.findByConcernedRoleRoleIdOrderBySubmittedAtDesc(
                                "6"
                        );

            } else {
                grievances =
                        grievanceRepository.findByConcernedRoleRoleIdOrderBySubmittedAtDesc(
                                "1"
                        );
            }

            model.addAttribute("grievances", grievances);
            return "grievances/grievance-list";

        } catch (Exception e) {
            logger.error("Failed to load grievances for user {}", auth.getName(), e);
            model.addAttribute("errorMessage", "Could not load grievances.");
            return "grievances/grievance-list";
        }
    }

    // Return grievance details for the AJAX detail modal.
    @GetMapping("/grievances/{id}/detail")
    @PreAuthorize("hasAnyRole('CONTROLLER','INSTITUTE','ADMIN', 'DEPT ADMIN')")
    @ResponseBody
    public ResponseEntity<?> detail(
            @PathVariable Long id,
            Authentication auth) {

        try {
            Grievance grievance = grievanceRepository.findById(id)
                    .orElseThrow(() ->
                            new EntityNotFoundException("Grievance not found"));

            if (auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("ROLE_INSTITUTE"))) {

                Short myInstituteId = getInstituteIdForUser(auth.getName());

                if (grievance.getConcernedInstitute() == null
                        || !grievance.getConcernedInstitute()
                                .getInstituteId().equals(myInstituteId)) {
                    return ResponseEntity.status(403)
                            .body(Map.of("error", "Forbidden"));
                }
            }

            Map<String, Object> dto = new java.util.LinkedHashMap<>();

            dto.put("id", grievance.getId());
            dto.put("ticketCode", grievance.getTicketCode());
            dto.put("submittedBy", grievance.getSubmittedBy());
            dto.put("category", grievance.getCategory().getName());
            dto.put("message", grievance.getMessage());
            dto.put("submittedAt", grievance.getSubmittedAt().toString());
            dto.put("status", grievance.getStatus());
            dto.put(
                    "institute",
                    grievance.getConcernedInstitute() != null
                            ? grievance.getConcernedInstitute().getInstituteName()
                            : null
            );

            return ResponseEntity.ok(dto);

        } catch (EntityNotFoundException e) {
            return ResponseEntity.notFound().build();

        } catch (Exception e) {
            logger.error("Failed to retrieve grievance details for ID {}", id, e);
            return ResponseEntity.internalServerError().build();
        }
    }

    // Staff: change grievance status.
    @PostMapping("/grievances/{id}/status")
    @PreAuthorize("hasAnyRole('CONTROLLER','INSTITUTE','ADMIN', 'DEPT ADMIN')")
    @ResponseBody
    public ResponseEntity<?> updateStatus(
            @PathVariable Long id,
            @RequestBody Map<String, String> payload,
            Authentication auth) {

        try {
            Grievance grievance = grievanceRepository.findById(id)
                    .orElseThrow(() ->
                            new EntityNotFoundException("Grievance not found"));

            // Re-verify institute permission to prevent URL tampering.
            if (auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("ROLE_INSTITUTE"))) {

                Short myInstituteId = getInstituteIdForUser(auth.getName());

                if (grievance.getConcernedInstitute() == null
                        || !grievance.getConcernedInstitute()
                                .getInstituteId().equals(myInstituteId)) {
                    return ResponseEntity.status(403)
                            .body(Map.of("error", "Forbidden"));
                }
            }

            String newStatus = payload != null ? payload.get("status") : null;

            if ("OPEN".equals(newStatus) || "RESOLVED".equals(newStatus)) {
                grievance.setStatus(newStatus);
                grievanceRepository.save(grievance);

                return ResponseEntity.ok(Map.of(
                        "message", "Status updated to " + newStatus
                ));
            }

            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Invalid status"));

        } catch (EntityNotFoundException e) {
            // Use status(404), because notFound() does not support body().
            return ResponseEntity.status(404)
                    .body(Map.of("error", "Grievance not found"));

        } catch (Exception e) {
            logger.error("Failed to update grievance status for ID {}", id, e);

            return ResponseEntity.internalServerError()
                    .body(Map.of("error", "Update failed"));
        }
    }

    // Fetch institutes for the applicant grievance form.
    @GetMapping("/applicants/grievances/institutes")
    @ResponseBody
    @PreAuthorize("hasRole('APPLICANT')")
    public ResponseEntity<?> getInstitutes() {
        try {
            List<Map<String, Object>> list =
                    instituteService.getAllInstitutes().stream()
                            .map(i -> Map.<String, Object>of(
                                    "id", i.getInstituteId(),
                                    "name", i.getInstituteName()
                            ))
                            .toList();

            return ResponseEntity.ok(list);

        } catch (Exception e) {
            logger.error("Failed to retrieve institutes", e);
            return ResponseEntity.internalServerError().build();
        }
    }

    private Short getInstituteIdForUser(String username) {
        return instituteService.getInstituteIdByUsername(username);
    }
}
