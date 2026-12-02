package nic.meg.mcap.controllers;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import lombok.RequiredArgsConstructor;
import nic.meg.mcap.dto.response.ApplicantPreferenceDTO;
import nic.meg.mcap.dto.response.ApplicationStatusResponseDTO;
import nic.meg.mcap.dto.response.PagedResponse;
import nic.meg.mcap.dto.response.UnallottedAcademicDetailsDTO;
import nic.meg.mcap.dto.response.UnallottedApplicantDTO;
import nic.meg.mcap.dto.response.UnallottedPersonalDetailsDTO;
import nic.meg.mcap.entities.Application;
import nic.meg.mcap.entities.ApplicantProgrammePreference;
import nic.meg.mcap.entities.Document;
import nic.meg.mcap.enums.AllotmentStatus;
import nic.meg.mcap.enums.ApplicantType;
import nic.meg.mcap.enums.Shift;
import nic.meg.mcap.repositories.AddressRepository;
import nic.meg.mcap.repositories.ProgrammePreferenceRepository;
import nic.meg.mcap.repositories.ApplicationRepository;
import nic.meg.mcap.repositories.SeatAllotmentRepository;
import nic.meg.mcap.services.AcademicService;
import nic.meg.mcap.services.DocumentService;
import nic.meg.mcap.services.InstituteService;
import nic.meg.mcap.services.PdfGenerationService;

/**
 * Read-only browsing of every REGULAR, SUBMITTED applicant (any
 * applicantType) who has this institute among their active preferences —
 * INCLUDING applicants already ACCEPTED (anywhere, by any institute). Pairs
 * with ManualAllotmentController, which handles the actual "Allot This
 * Applicant" action from here for everyone who isn't ACCEPTED yet.
 *
 * allotmentStatus (see UnallottedApplicantDTO) reflects: ACCEPTED first if
 * the applicant holds an accepted seat anywhere at all (checked globally,
 * since that seat may be at a completely different institute than the one
 * viewing this list); otherwise this institute's own most recent status for
 * them (PENDING, REJECTED, UNATTENDED, etc., or "Not Allotted" if there's no
 * seat_allotment row at all). When ACCEPTED, acceptedElsewhereInstituteName/
 * ProgrammeName/Shift are populated so the UI can show "View Allotment
 * Details" instead of an Allot button.
 *
 * Everything here is deliberately read-only — no POST/edit endpoints.
 * Personal and academic details are built into their own display DTOs
 * (UnallottedPersonalDetailsDTO / UnallottedAcademicDetailsDTO) so codes are
 * resolved to names and irrelevant fields (JEE/GATE/NET scores) are left
 * out — this reuses the underlying entities/services but not the raw
 * edit-form DTOs the applicant-facing and verification pages use.
 */
@Controller
@RequestMapping("/api/institute/unallotted")
@RequiredArgsConstructor
public class UnallottedApplicantController {

    private static final Logger logger = LoggerFactory.getLogger(UnallottedApplicantController.class);

    private final InstituteService instituteService;
    private final ApplicationRepository applicationRepository;
    private final ProgrammePreferenceRepository preferenceRepository;
    private final AddressRepository addressRepository;
    private final SeatAllotmentRepository seatAllotmentRepository;
    private final AcademicService academicService;
    private final DocumentService documentService;
    private final PdfGenerationService pdfGenerationService;

    // =========================================================================
    // LIST
    // Paginated (20 per page by default) and optionally filtered by the
    // applicant's current allotmentStatus. That status is computed per
    // applicant (their single most recent seat_allotment row, if any) rather
    // than stored on Application, so filtering and pagination both happen
    // after the DB fetch, in the same place the status itself is computed —
    // this list is institute+programme scoped so the in-memory set stays
    // small. Includes ACCEPTED applicants too (see
    // findRegularSubmittedApplicantsForInstitute) — the UI shows a "View
    // Allotment Details" action for them instead of "Allot This Applicant".
    // =========================================================================
    @GetMapping("/list")
    @ResponseBody
    public ResponseEntity<?> listUnallotted(
            @RequestParam("applicantType") ApplicantType applicantType,
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "programmeOfferedId", required = false) Integer programmeOfferedId,
            @RequestParam(value = "shift", required = false) Shift shift,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size,
            Authentication auth) {

        AllotmentStatus statusFilter = null;
        boolean filterNotAllotted = false;
        if (status != null && !status.isBlank()) {
            if ("NOT_ALLOTTED".equalsIgnoreCase(status)) {
                filterNotAllotted = true;
            } else {
                try {
                    statusFilter = AllotmentStatus.valueOf(status.trim().toUpperCase());
                } catch (IllegalArgumentException e) {
                    return ResponseEntity.badRequest().body(Map.of("message", "Unknown status filter: " + status));
                }
            }
        }

        Short instituteId = instituteService.getInstituteIdByUsername(auth.getName());
        String normalizedName = (name == null || name.isBlank()) ? null : name.trim();

        List<Application> applications = applicationRepository.findRegularSubmittedApplicantsForInstitute(
                instituteId, applicantType, normalizedName, programmeOfferedId, shift);

        List<UnallottedApplicantDTO> all = applications.stream()
                .map(a -> toListDTO(a, instituteId))
                .collect(Collectors.toList());

        final boolean wantNotAllotted = filterNotAllotted;
        final AllotmentStatus wantStatus = statusFilter;
        List<UnallottedApplicantDTO> filtered = all.stream()
                .filter(d -> {
                    if (wantNotAllotted) {
                        return "Not Allotted".equals(d.getAllotmentStatus());
                    }
                    if (wantStatus != null) {
                        return wantStatus.name().equals(d.getAllotmentStatus());
                    }
                    return true;
                })
                .collect(Collectors.toList());

        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? 20 : size;
        int totalElements = filtered.size();
        int totalPages = (int) Math.ceil(totalElements / (double) safeSize);
        int fromIndex = Math.min(safePage * safeSize, totalElements);
        int toIndex = Math.min(fromIndex + safeSize, totalElements);

        List<UnallottedApplicantDTO> pageContent = filtered.subList(fromIndex, toIndex);

        PagedResponse<UnallottedApplicantDTO> response = new PagedResponse<>(
                pageContent, safePage, safeSize, totalElements, totalPages,
                safePage >= totalPages - 1);

        return ResponseEntity.ok(response);
    }

    private UnallottedApplicantDTO toListDTO(Application a, Short instituteId) {
        String fullName = String.join(" ",
                a.getApplicant().getFirstName() != null ? a.getApplicant().getFirstName() : "",
                a.getApplicant().getLastName() != null ? a.getApplicant().getLastName() : "").trim();

        List<ApplicantProgrammePreference> prefsHere = preferenceRepository
                .findByApplicationApplicationIdOrderByPreferenceOrderAsc(a.getApplicationId()).stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsActive()))
                .filter(p -> p.getProgrammeOffered().getInstituteDepartment().getInstitute().getInstituteId().equals(instituteId))
                .sorted((p1, p2) -> Integer.compare(p1.getPreferenceOrder(), p2.getPreferenceOrder()))
                .collect(Collectors.toList());

        String prefsSummary = prefsHere.stream()
                .map(p -> "Pref " + p.getPreferenceOrder() + ": " + p.getProgrammeOffered().getProgramme().getProgrammeName()
                        + " (" + p.getProgrammeOffered().getShift() + ")")
                .collect(Collectors.joining("; "));

        boolean isCuet = a.getApplicantType() == ApplicantType.WITH_ENTRANCE;

        // ACCEPTED is checked GLOBALLY first (any institute, any programme) —
        // an applicant may be ACCEPTED at a completely different institute
        // than the one viewing this list, and that's exactly the case this UI
        // needs to surface ("View Allotment Details" instead of an Allot
        // button). Only if no ACCEPTED row exists anywhere do we fall back to
        // this institute's own most recent status (PENDING/REJECTED/etc, or
        // "Not Allotted").
        var accepted = seatAllotmentRepository
                .findFirstByApplicationApplicationIdAndStatusOrderByIdDesc(a.getApplicationId(), AllotmentStatus.ACCEPTED);

        String allotmentStatus = accepted.isPresent()
                ? AllotmentStatus.ACCEPTED.name()
                : seatAllotmentRepository
                .findLatestForApplicationAtInstitute(a.getApplicationId(), instituteId)
                .stream()
                .findFirst()
                .map(sa -> sa.getStatus().name())
                .orElse("Not Allotted");

        UnallottedApplicantDTO.UnallottedApplicantDTOBuilder builder = UnallottedApplicantDTO.builder()
                .applicationId(a.getApplicationId())
                .applicationNo(a.getApplicationNo())
                .applicantId(a.getApplicant().getApplicantId().toString())
                .fullName(fullName)
                .phoneNumber(a.getApplicant().getPhoneNumber())
                .applicantType(a.getApplicantType().name())
                .routeLabel(isCuet ? "CUET" : "Non-CUET")
                .applicantPool(a.getApplicantPool() != null ? a.getApplicantPool().name() : null)
                .preferencesAtThisInstitute(prefsSummary)
                .allotmentStatus(allotmentStatus);

        accepted.ifPresent(sa -> builder
                .acceptedElsewhereInstituteName(sa.getProgrammeOffered().getInstituteDepartment().getInstitute().getInstituteName())
                .acceptedElsewhereProgrammeName(sa.getProgrammeOffered().getProgramme().getProgrammeName())
                .acceptedElsewhereShift(sa.getProgrammeOffered().getShift().name()));

        return builder.build();
    }

    // =========================================================================
    // Shared institute-authorization resolver: confirms this institute is
    // actually among the applicant's active preferences before allowing any
    // read access — an institute should not be able to browse an applicant's
    // details just by guessing an applicationId if that applicant never
    // applied to them.
    // =========================================================================
    private Application resolveApplicationForInstitute(Long applicationId, Authentication auth) {
        Short instituteId = instituteService.getInstituteIdByUsername(auth.getName());

        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException(
                        "Application not found with ID: " + applicationId));

        boolean appliedHere = preferenceRepository
                .findByApplicationApplicationIdOrderByPreferenceOrderAsc(applicationId).stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsActive()))
                .anyMatch(p -> p.getProgrammeOffered().getInstituteDepartment().getInstitute().getInstituteId().equals(instituteId));

        if (!appliedHere) {
            throw new SecurityException("This applicant has not applied to your institute.");
        }
        return application;
    }

    // =========================================================================
    // PERSONAL DETAILS (read-only)
    // Built directly from the Applicant entity rather than reusing
    // PersonalDetailsRequestDTO — that DTO only carries raw master-data codes
    // (it doubles as the applicant's own edit-form payload), whereas this
    // view resolves every code to its human-readable name so an institute
    // reviewer never sees a bare code like "ST" or "356".
    // =========================================================================
    @GetMapping("/{applicationId}/personal-details")
    @ResponseBody
    public ResponseEntity<?> getPersonalDetails(@PathVariable Long applicationId, Authentication auth) {
        try {
            Application application = resolveApplicationForInstitute(applicationId, auth);
            nic.meg.mcap.entities.Applicant applicant = application.getApplicant();

            List<nic.meg.mcap.entities.Address> addresses = addressRepository.findByEntityId(applicant.getApplicantId());
            nic.meg.mcap.entities.Address permAddress = addresses.stream()
                    .filter(a -> "Permanent".equalsIgnoreCase(a.getAddressType())).findFirst().orElse(null);
            nic.meg.mcap.entities.Address commAddress = addresses.stream()
                    .filter(a -> "Communication".equalsIgnoreCase(a.getAddressType())).findFirst().orElse(null);

            UnallottedPersonalDetailsDTO dto = UnallottedPersonalDetailsDTO.builder()
                    .firstName(applicant.getFirstName())
                    .middleName(applicant.getMiddleName())
                    .lastName(applicant.getLastName())
                    .dateOfBirth(applicant.getDateOfBirth())
                    .gender(applicant.getGender() != null ? applicant.getGender().getGenderName() : null)
                    .communityCategory(applicant.getCommunityCategory() != null ? applicant.getCommunityCategory().getCategoryName() : null)
                    .countryPhoneCode(applicant.getCountryPhoneCode())
                    .phoneNumber(applicant.getPhoneNumber())
                    .email(applicant.getEmail())
                    .maritalStatus(applicant.getMaritalStatus() != null ? applicant.getMaritalStatus().getStatusName() : null)
                    .religion(applicant.getReligion() != null ? applicant.getReligion().getReligionName() : null)
                    .countryOfOrigin(applicant.getCountryOfOrigin() != null ? applicant.getCountryOfOrigin().getCountryName() : null)
                    .fatherName(applicant.getFatherName())
                    .motherName(applicant.getMotherName())
                    .guardianPrefix(applicant.getGuardianPrefix())
                    .guardianName(applicant.getGuardianName())
                    .guardianRelationship(applicant.getGuardianRelationship() != null ? applicant.getGuardianRelationship().getValue() : null)
                    .permanentAddress(toAddressDto(permAddress))
                    .communicationAddress(toAddressDto(commAddress))
                    .hasDomicileCertificate(applicant.getHasDomicileCertificate())
                    .isDifferentlyAbled(applicant.getIsDifferentlyAbled())
                    .hasNccCertificate(applicant.getHasNccCertificate())
                    .hasNssCertificate(applicant.getHasNssCertificate())
                    .hasBackwardAreaCertificate(applicant.getHasBackwardAreaCertificate())
                    .hasAnyOtherRelevantCertificate(applicant.getHasAnyOtherRelevantCertificate())
                    .build();

            return ResponseEntity.ok(dto);
        } catch (jakarta.persistence.EntityNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("message", "Requested record not found."));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    private UnallottedPersonalDetailsDTO.AddressDTO toAddressDto(nic.meg.mcap.entities.Address address) {
        if (address == null) {
            return null;
        }
        return UnallottedPersonalDetailsDTO.AddressDTO.builder()
                .addressLine1(address.getAddressLine1())
                .addressLine2(address.getAddressLine2())
                .pincode(address.getPincode())
                .state(address.getState() != null ? address.getState().getStateName() : null)
                .district(address.getDistrict() != null ? address.getDistrict().getDistrictName() : null)
                .townVillage(address.getTownVillage())
                .build();
    }

    // =========================================================================
    // ACADEMIC DETAILS (read-only)
    // Narrowed to what actually matters for a manual allotment decision: the
    // applicant's latest qualification and CUET score only. JEE/GATE/NET are
    // deliberately left out of this view.
    // =========================================================================
    @GetMapping("/{applicationId}/academic-details")
    @ResponseBody
    public ResponseEntity<?> getAcademicDetails(@PathVariable Long applicationId, Authentication auth) {
        try {
            Application application = resolveApplicationForInstitute(applicationId, auth);
            String applicantNo = application.getApplicant().getApplicantNo();
            var fullDetails = academicService.getAcademicDetails(applicantNo);

            List<UnallottedAcademicDetailsDTO.LatestQualificationDTO> latest = fullDetails.getLatestRecords().stream()
                    .map(r -> UnallottedAcademicDetailsDTO.LatestQualificationDTO.builder()
                            .qualificationLevel(r.getQualificationLevel())
                            .boardOrUniversity(r.getBoardOrUniversity())
                            .schoolOrCollege(r.getSchoolOrCollege())
                            .streamOrMajor(r.getStreamOrMajor())
                            .dateOfPassing(r.getDateOfPassing())
                            .percentage(r.getPercentage())
                            .build())
                    .collect(Collectors.toList());

            UnallottedAcademicDetailsDTO.CuetScoreSummaryDTO cuetSummary = null;
            if (fullDetails.isProvideCuetScores() && fullDetails.getCuetScore() != null) {
                var cuet = fullDetails.getCuetScore();
                List<UnallottedAcademicDetailsDTO.CuetSubjectScoreSummaryDTO> subjects = cuet.getSubjectScores() == null
                        ? List.of()
                        : cuet.getSubjectScores().stream()
                        .map(s -> UnallottedAcademicDetailsDTO.CuetSubjectScoreSummaryDTO.builder()
                                .subjectName(s.getSubjectName())
                                .score(s.getScore())
                                .percentile(s.getPercentile())
                                .build())
                        .collect(Collectors.toList());

                cuetSummary = UnallottedAcademicDetailsDTO.CuetScoreSummaryDTO.builder()
                        .applicationNumber(cuet.getApplicationNumber())
                        .yearOfExam(cuet.getYearOfExam())
                        .rollNumber(cuet.getRollNumber())
                        .subjectScores(subjects)
                        .build();
            }

            UnallottedAcademicDetailsDTO dto = UnallottedAcademicDetailsDTO.builder()
                    .applicationId(applicationId)
                    .latestQualifications(latest)
                    .cuetScore(cuetSummary)
                    .build();

            return ResponseEntity.ok(dto);
        } catch (jakarta.persistence.EntityNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("message", "Requested record not found."));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    // =========================================================================
    // PREFERENCES (full list, every institute — not just this one, so the
    // reviewing institute has full context on where else the applicant applied)
    // =========================================================================
    @GetMapping("/{applicationId}/preferences")
    @ResponseBody
    public ResponseEntity<?> getPreferences(@PathVariable Long applicationId, Authentication auth) {
        try {
            resolveApplicationForInstitute(applicationId, auth);

            List<ApplicantPreferenceDTO> prefs = preferenceRepository
                    .findByApplicationApplicationIdOrderByPreferenceOrderAsc(applicationId).stream()
                    .filter(p -> Boolean.TRUE.equals(p.getIsActive()))
                    .map(p -> ApplicantPreferenceDTO.builder()
                            .preferenceOrder(p.getPreferenceOrder())
                            .programmeOfferedId(p.getProgrammeOffered().getProgrammeOfferedId())
                            .programmeName(p.getProgrammeOffered().getProgramme().getProgrammeName())
                            .instituteName(p.getProgrammeOffered().getInstituteDepartment().getInstitute().getInstituteName())
                            .shift(p.getProgrammeOffered().getShift().name())
                            .build())
                    .collect(Collectors.toList());

            return ResponseEntity.ok(prefs);
        } catch (jakarta.persistence.EntityNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("message", "Requested record not found."));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    // =========================================================================
    // DOCUMENTS (read-only fragment — reuses the exact same, already read-only
    // applicant/fragments/document-review template used by the verification
    // page's document modal)
    // =========================================================================
    @GetMapping("/{applicationId}/document-review")
    public String getDocumentReviewFragment(Model model, @PathVariable Long applicationId, Authentication auth) {
        try {
            Application application = resolveApplicationForInstitute(applicationId, auth);
            String applicantNo = application.getApplicant().getApplicantNo();

            ApplicationStatusResponseDTO status = new ApplicationStatusResponseDTO();
            status.setFormLocked(true);
            model.addAttribute("status", status);

            Map<String, String> requiredDocTypes = documentService.getRequiredDocumentTypes(applicantNo, applicationId);
            List<Document> uploadedDocuments = documentService.getUploadedDocuments(applicantNo);
            Map<String, Document> uploadedDocsMap = uploadedDocuments.stream()
                    .collect(Collectors.toMap(Document::getDocumentType, doc -> doc, (doc1, doc2) -> doc1));

            model.addAttribute("requiredDocTypes", requiredDocTypes);
            model.addAttribute("uploadedDocsMap", uploadedDocsMap);
            model.addAttribute("isDocumentsFinalized", true);

            return "applicant/fragments/document-review";

        } catch (jakarta.persistence.EntityNotFoundException e) {
            model.addAttribute("errorMessage", "Requested record not found.");
            return "fragments/error-message";
        } catch (SecurityException e) {
            model.addAttribute("errorMessage", e.getMessage());
            return "fragments/error-message";
        } catch (org.springframework.dao.DataAccessException e) {
            model.addAttribute("errorMessage", "Unable to load documents. Please try again.");
            return "fragments/error-message";
        }
    }

    // =========================================================================
    // APPLICATION FORM PDF (view/download) — same generated form the
    // verification page's "Application Form" button shows, just reached via
    // applicationId instead of allotmentId, since an unallotted applicant has
    // no allotment row to key off yet. Ownership is verified the same way
    // every other endpoint in this controller does: the applicant must have
    // an active preference for this institute.
    // =========================================================================
    @GetMapping("/{applicationId}/application-pdf")
    @ResponseBody
    public ResponseEntity<?> getApplicationPdf(@PathVariable Long applicationId,
                                               @RequestParam(defaultValue = "inline") String mode,
                                               Authentication auth) throws IOException {
        try {
            Application application = resolveApplicationForInstitute(applicationId, auth);
            String applicantNo = application.getApplicant().getApplicantNo();

            byte[] pdfBytes = pdfGenerationService.generateApplicationPdf(applicationId, applicantNo);

            String disposition = "download".equalsIgnoreCase(mode) ? "attachment" : "inline";
            String filename = "application-" + applicationId + ".pdf";

            return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                    .header("Content-Disposition", disposition + "; filename=\"" + filename + "\"")
                    .body(pdfBytes);
        } catch (jakarta.persistence.EntityNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("message", "Requested record not found."));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }
}