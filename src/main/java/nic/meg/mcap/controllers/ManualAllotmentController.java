package nic.meg.mcap.controllers;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import lombok.RequiredArgsConstructor;
import nic.meg.mcap.dto.request.ManualAllotRequestDTO;
import nic.meg.mcap.dto.response.ManualAllotResultDTO;
import nic.meg.mcap.dto.response.ManualAllotmentProgrammeDTO;
import nic.meg.mcap.entities.AdmissionWindow;
import nic.meg.mcap.entities.Applicant;
import nic.meg.mcap.entities.Application;
import nic.meg.mcap.entities.Payment;
import nic.meg.mcap.entities.ProgrammeOffered;
import nic.meg.mcap.entities.SeatAllotment;
import nic.meg.mcap.entities.SeatMatrix;
import nic.meg.mcap.entities.User;
import nic.meg.mcap.enums.AllotmentSource;
import nic.meg.mcap.enums.AllotmentStatus;
import nic.meg.mcap.enums.ApplicantType;
import nic.meg.mcap.enums.Shift;
import nic.meg.mcap.repositories.ApplicationRepository;
import nic.meg.mcap.repositories.PaymentRepository;
import nic.meg.mcap.repositories.ProgrammesOfferedRepository;
import nic.meg.mcap.repositories.SeatAllotmentRepository;
import nic.meg.mcap.repositories.SeatMatrixRepository;
import nic.meg.mcap.repositories.UserRepository;
import nic.meg.mcap.services.InstituteSeatFeeService;
import nic.meg.mcap.services.InstituteService;
import nic.meg.mcap.services.PdfGenerationService;

/**
 * Manual allotment flow: an institute picks a programme (with visible
 * remaining seats) for a REGULAR applicant who was never matched by the
 * automated engine.
 *
 * IMPORTANT: no seat_allotment row is created until the institute has
 * confirmed the offline payment. Picking a programme (/allot) is a pure
 * validation step — it checks availability and returns the fee details, but
 * writes nothing to the database. The only write in this whole controller is
 * in confirmPayOffline(), and the row it creates goes straight in as
 * ACCEPTED. A seat_allotment row with AllotmentSource.MANUAL must never
 * exist with status PENDING (or any status other than ACCEPTED) — there is
 * no "dangling"/resumable manual allotment to cancel or resume, because
 * nothing is ever persisted before the payment is finalized.
 *
 * Safety invariant this whole controller exists to protect: an applicant may
 * NEVER hold more than one ACCEPTED seat_allotment row across the entire
 * system (they may still have earlier PENDING/REJECTED/UNATTENDED rows from
 * prior rounds — those don't count and don't block a manual allotment). The
 * check is re-verified immediately before every write, not just relied on
 * from the unallotted-list query.
 */
@Controller
@RequestMapping("/api/institute/manual-allotment")
@RequiredArgsConstructor
public class ManualAllotmentController {

    private static final Logger logger = LoggerFactory.getLogger(ManualAllotmentController.class);

    private final InstituteService instituteService;
    private final ApplicationRepository applicationRepository;
    private final ProgrammesOfferedRepository programmesOfferedRepository;
    private final SeatMatrixRepository seatMatrixRepository;
    private final SeatAllotmentRepository seatAllotmentRepository;
    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final InstituteSeatFeeService instituteSeatFeeService;
    private final PdfGenerationService pdfGenerationService;

    // =========================================================================
    // PROGRAMME PICKER — all programmes at this institute, with seats
    // =========================================================================
    @GetMapping("/programmes")
    @ResponseBody
    public ResponseEntity<?> getProgrammes(
            @RequestParam("applicationId") Long applicationId,
            @RequestParam(value = "shift", required = false) Shift shift,
            Authentication auth) {

        Short instituteId = instituteService.getInstituteIdByUsername(auth.getName());

        Application application = applicationRepository.findById(applicationId).orElse(null);
        if (application == null) {
            return ResponseEntity.status(404).body(Map.of("message", "Application not found."));
        }

        if (seatAllotmentRepository.existsByApplicationApplicationIdAndStatus(applicationId, AllotmentStatus.ACCEPTED)) {
            return ResponseEntity.status(409).body(Map.of(
                    "resumable", false,
                    "message", "This applicant has already been allotted a seat. Refresh the list."));
        }

        List<ProgrammeOffered> programmes = (shift != null)
                ? programmesOfferedRepository.findByInstituteDepartment_Institute_InstituteIdAndShift(instituteId, shift)
                : programmesOfferedRepository.findByInstituteDepartment_Institute_InstituteId(instituteId);

        List<Integer> poIds = programmes.stream().map(ProgrammeOffered::getProgrammeOfferedId).collect(Collectors.toList());
        Map<Integer, Long> acceptedCounts = seatAllotmentRepository.countAcceptedOnlyByProgrammeOfferedIds(poIds);

        List<ManualAllotmentProgrammeDTO> result = programmes.stream().map(po -> {
            SeatMatrix sm = seatMatrixRepository.findByProgrammeOfferedProgrammeOfferedId(po.getProgrammeOfferedId()).orElse(null);
            int total = (sm != null && sm.getTotalSeats() != null) ? sm.getTotalSeats() : 0;
            int occupied = acceptedCounts.getOrDefault(po.getProgrammeOfferedId(), 0L).intValue();
            int remaining = total - occupied;
            return ManualAllotmentProgrammeDTO.builder()
                    .programmeOfferedId(po.getProgrammeOfferedId())
                    .programmeName(po.getProgramme().getProgrammeName())
                    .shift(po.getShift().name())
                    .totalSeats(total)
                    .occupiedSeats(occupied)
                    .remainingSeats(remaining)
                    .canAllot(remaining > 0)
                    .build();
        }).collect(Collectors.toList());

        return ResponseEntity.ok(result);
    }

    // =========================================================================
    // ALLOT — pure validation step. Confirms the programme still has room and
    // returns fee details for the confirmation UI. Deliberately does NOT write
    // a seat_allotment row — nothing is persisted until Pay Offline is
    // confirmed, so there is never a dangling/cancellable row to worry about.
    // =========================================================================
    @PostMapping("/allot")
    @ResponseBody
    public ResponseEntity<?> allot(@RequestBody ManualAllotRequestDTO dto, Authentication auth) {
        Short instituteId = instituteService.getInstituteIdByUsername(auth.getName());

        Application application = applicationRepository.findById(dto.getApplicationId()).orElse(null);
        if (application == null) {
            return ResponseEntity.status(404).body(Map.of("message", "Application not found."));
        }

        ProgrammeOffered po = programmesOfferedRepository.findById(dto.getProgrammeOfferedId()).orElse(null);
        if (po == null) {
            return ResponseEntity.status(404).body(Map.of("message", "Programme not found."));
        }

        Short actualInstituteId = po.getInstituteDepartment().getInstitute().getInstituteId();
        if (!actualInstituteId.equals(instituteId)) {
            return ResponseEntity.status(403).body(Map.of("message", "This programme does not belong to your institute."));
        }

        // ---- SAFETY GATE 1: applicant must not already hold an ACCEPTED seat ----
        if (seatAllotmentRepository.existsByApplicationApplicationIdAndStatus(dto.getApplicationId(), AllotmentStatus.ACCEPTED)) {
            return ResponseEntity.status(409).body(Map.of(
                    "message", "This applicant has already been allotted a seat in another programme/institute. "
                            + "An applicant may only hold one seat allotment at a time."));
        }

        // ---- SAFETY GATE 2: seat must actually be available right now ----
        SeatMatrix sm = seatMatrixRepository.findByProgrammeOfferedProgrammeOfferedId(po.getProgrammeOfferedId()).orElse(null);
        int total = (sm != null && sm.getTotalSeats() != null) ? sm.getTotalSeats() : 0;
        long occupied = seatAllotmentRepository
                .countAcceptedOnlyByProgrammeOfferedIds(List.of(po.getProgrammeOfferedId()))
                .getOrDefault(po.getProgrammeOfferedId(), 0L);
        if (occupied >= total) {
            return ResponseEntity.status(409).body(Map.of(
                    "message", "No seats remaining in this programme. Please choose another."));
        }

        if (sm == null) {
            return ResponseEntity.status(409).body(Map.of(
                    "message", "No seat matrix configured for this programme — cannot allot."));
        }

        // No seat_allotment row is written here. This is a validation-only
        // step; the applicant/programme pair is echoed back to the client so
        // it can be sent again, unchanged, to /pay-offline once the institute
        // confirms the fee has actually been paid.
        BigDecimal fee = instituteSeatFeeService.resolveAcceptanceFee(po.getProgrammeOfferedId());

        ManualAllotResultDTO result = ManualAllotResultDTO.builder()
                .applicationId(application.getApplicationId())
                .programmeOfferedId(po.getProgrammeOfferedId())
                .programmeName(po.getProgramme().getProgrammeName())
                .instituteName(po.getInstituteDepartment().getInstitute().getInstituteName())
                .shift(po.getShift().name())
                .acceptanceFee(fee)
                .message("Seat is available. Choose how the fee will be paid.")
                .build();

        return ResponseEntity.ok(result);
    }

    // =========================================================================
    // PAY OFFLINE — institute confirms the applicant has already paid in
    // person/by other means. This is the ONLY place in this controller that
    // writes a seat_allotment row, and it is created directly as ACCEPTED —
    // never PENDING. Requires the caller to have already obtained explicit
    // double-confirmation client-side (this endpoint itself only accepts the
    // request if "confirmed": true is present, as a server-side guard against
    // a stray/duplicate click). All safety gates from /allot are re-checked
    // here since time may have passed since the applicant/programme pair was
    // first validated.
    // =========================================================================
    @PostMapping("/pay-offline")
    @ResponseBody
    @Transactional
    public ResponseEntity<?> confirmPayOffline(@RequestBody ManualAllotRequestDTO dto,
                                               Authentication auth) {
        Short instituteId = instituteService.getInstituteIdByUsername(auth.getName());

        if (!Boolean.TRUE.equals(dto.getConfirmed())) {
            return ResponseEntity.badRequest().body(Map.of("message", "Confirmation is required to mark this as paid offline."));
        }

        Application application = applicationRepository.findById(dto.getApplicationId()).orElse(null);
        if (application == null) {
            return ResponseEntity.status(404).body(Map.of("message", "Application not found."));
        }

        ProgrammeOffered po = programmesOfferedRepository.findById(dto.getProgrammeOfferedId()).orElse(null);
        if (po == null) {
            return ResponseEntity.status(404).body(Map.of("message", "Programme not found."));
        }

        Short actualInstituteId = po.getInstituteDepartment().getInstitute().getInstituteId();
        if (!actualInstituteId.equals(instituteId)) {
            return ResponseEntity.status(403).body(Map.of("message", "This programme does not belong to your institute."));
        }

        // ---- SAFETY GATE 1 (re-checked): applicant must not already hold an ACCEPTED seat ----
        if (seatAllotmentRepository.existsByApplicationApplicationIdAndStatus(dto.getApplicationId(), AllotmentStatus.ACCEPTED)) {
            return ResponseEntity.status(409).body(Map.of(
                    "message", "This applicant has already been allotted a seat in another programme/institute. "
                            + "An applicant may only hold one seat allotment at a time."));
        }

        // ---- SAFETY GATE 2 (re-checked): seat must actually be available right now ----
        SeatMatrix sm = seatMatrixRepository.findByProgrammeOfferedProgrammeOfferedId(po.getProgrammeOfferedId()).orElse(null);
        int total = (sm != null && sm.getTotalSeats() != null) ? sm.getTotalSeats() : 0;
        long occupied = seatAllotmentRepository
                .countAcceptedOnlyByProgrammeOfferedIds(List.of(po.getProgrammeOfferedId()))
                .getOrDefault(po.getProgrammeOfferedId(), 0L);
        if (occupied >= total) {
            return ResponseEntity.status(409).body(Map.of(
                    "message", "No seats remaining in this programme. Please choose another."));
        }
        if (sm == null) {
            return ResponseEntity.status(409).body(Map.of(
                    "message", "No seat matrix configured for this programme — cannot allot."));
        }

        AdmissionWindow window = sm.getAdmissionWindow();
        Applicant applicant = application.getApplicant();
        boolean isCuet = application.getApplicantType() == ApplicantType.WITH_ENTRANCE;

        User actingUser = userRepository.findByUsername(auth.getName()).orElse(null);

        SeatAllotment sa = new SeatAllotment();
        sa.setApplication(application);
        sa.setApplicant(applicant);
        sa.setAdmissionWindow(window);
        sa.setProgrammeOffered(po);
        sa.setChosenShift(po.getShift());
        sa.setRoundType(isCuet ? "CUET" : "NONCUET");
        // Sentinel phase number for manual allotments — deliberately far outside
        // any real system phase range (system phases are small integers starting
        // at 1), so this row is never touched by SeatAllotmentServiceImpl's
        // markStalePendingAsUnattended() phase sweep. Kept even though the row
        // is created ACCEPTED, since nothing here relies on that sweep skipping
        // ACCEPTED rows only by luck.
        sa.setPhaseNo(9999);
        sa.setPreferenceNo(null); // not from a ranked preference — this is a direct manual placement
        sa.setStatus(AllotmentStatus.ACCEPTED);
        sa.setReservationUsed(applicant.getCommunityCategory() != null
                ? applicant.getCommunityCategory().getCategoryName() : null);
        sa.setAllotmentSource(AllotmentSource.MANUAL);
        sa.setAllottedByUserId(actingUser != null ? actingUser.getUserId() : null);

        seatAllotmentRepository.save(sa);

        BigDecimal fee = instituteSeatFeeService.resolveAcceptanceFee(po.getProgrammeOfferedId());

        // Record a matching Payment row so the rest of the system (seat-fee
        // receipt generation, admission-fee-paid checks, etc.) sees this
        // exactly like any other successfully paid seat acceptance fee — the
        // orderId follows the same "SEAT_{allotmentId}_{timestamp}" convention
        // PaymentRepository's allotment-lookup queries rely on. Without this,
        // ACCEPTED manual allotments looked fine on the surface but the
        // applicant's "Download Receipt" button would fail, since receipt
        // generation requires a real PAYMENT_SUCCESS row.
        Payment payment = new Payment();
        payment.setOrderId("SEAT_" + sa.getId() + "_" + System.currentTimeMillis());
        payment.setAmount(fee != null ? fee.doubleValue() : 0.0);
        payment.setCurrency("INR");
        payment.setCustomerId(applicant.getApplicantNo());
        payment.setStatus("PAYMENT_SUCCESS");
        payment.setPaymentMethod("OFFLINE");
        payment.setCreatedAt(java.time.LocalDateTime.now());
        payment.setUpdatedAt(java.time.LocalDateTime.now());
        paymentRepository.save(payment);

        logger.info("Manual allotment created and marked ACCEPTED via offline payment: allotmentId={}, applicationId={}, programmeOfferedId={}, confirmed by userId={} ({})",
                sa.getId(), application.getApplicationId(), po.getProgrammeOfferedId(),
                actingUser != null ? actingUser.getUserId() : null, auth.getName());

        return ResponseEntity.ok(Map.of(
                "message", "Applicant marked as ACCEPTED (offline payment confirmed).",
                "allotmentId", sa.getId()));
    }

    // =========================================================================
    // RECEIPT DOWNLOAD — lets the institute pull the same admission-fee
    // receipt the applicant sees on their dashboard, for a manually-allotted
    // (offline-paid) applicant. Institute-ownership is verified here before
    // delegating to the institute-side PDF variant, which itself skips the
    // applicant-identity check the applicant-facing endpoint does.
    // =========================================================================
    @GetMapping("/{allotmentId}/receipt")
    @ResponseBody
    public ResponseEntity<?> downloadReceipt(@PathVariable Long allotmentId,
                                             @RequestParam(defaultValue = "inline") String mode,
                                             Authentication auth) throws IOException {
        Short instituteId = instituteService.getInstituteIdByUsername(auth.getName());

        SeatAllotment sa = seatAllotmentRepository.findById(allotmentId).orElse(null);
        if (sa == null) {
            return ResponseEntity.status(404).body(Map.of("message", "Allotment not found."));
        }

        Short actualInstituteId = sa.getProgrammeOffered().getInstituteDepartment().getInstitute().getInstituteId();
        if (!actualInstituteId.equals(instituteId)) {
            return ResponseEntity.status(403).body(Map.of("message", "Unauthorized access to this allotment."));
        }

        if (sa.getAllotmentSource() != AllotmentSource.MANUAL || sa.getStatus() != AllotmentStatus.ACCEPTED) {
            return ResponseEntity.status(400).body(Map.of(
                    "message", "A receipt is only available for a manually-allotted applicant whose fee has been confirmed as paid."));
        }

        try {
            byte[] pdfBytes = pdfGenerationService.generateSeatFeeReceiptPdfForInstitute(allotmentId);
            String disposition = "download".equalsIgnoreCase(mode) ? "attachment" : "inline";
            String filename = "admission-fee-receipt-" + allotmentId + ".pdf";
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                    .header("Content-Disposition", disposition + "; filename=\"" + filename + "\"")
                    .body(pdfBytes);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of("message", "Admission fee payment is not complete for this allotment."));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", "Unauthorized access to this allotment."));
        }
    }

    /* Pay Online removed per admin decision — offline confirmation only.
       Endpoint commented out (not deleted) in case this is reinstated later.
    // =========================================================================
    // PAY ONLINE — no status change here. The allotment stays PENDING and the
    // applicant now sees it as a payable seat on their own dashboard, going
    // through the exact same payment flow (initiate-seat-fee, Razorpay,
    // webhook finalization -> acceptAllotment()) as any systematic allotment.
    // This endpoint exists purely to acknowledge the institute's action and
    // return a confirmation message for the UI.
    // =========================================================================
    @PostMapping("/{allotmentId}/pay-online-notify")
    @ResponseBody
    public ResponseEntity<?> notifyPayOnline(@PathVariable Long allotmentId, Authentication auth) {
        Short instituteId = instituteService.getInstituteIdByUsername(auth.getName());

        SeatAllotment sa = seatAllotmentRepository.findById(allotmentId).orElse(null);
        if (sa == null) {
            return ResponseEntity.status(404).body(Map.of("message", "Allotment not found."));
        }
        Short actualInstituteId = sa.getProgrammeOffered().getInstituteDepartment().getInstitute().getInstituteId();
        if (!actualInstituteId.equals(instituteId)) {
            return ResponseEntity.status(403).body(Map.of("message", "Unauthorized access to this allotment."));
        }

        logger.info("Manual allotment {} left PENDING for online payment (institute action by {})", allotmentId, auth.getName());

        return ResponseEntity.ok(Map.of(
                "message", "Payment is now available in the applicant's dashboard. They can log in and pay the seat acceptance fee online."));
    }
    */
}