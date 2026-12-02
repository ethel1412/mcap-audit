package nic.meg.mcap.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class UnallottedApplicantDTO {
    private Long applicationId;
    private String applicationNo;
    private String applicantId;   // UUID as string
    private String fullName;
    private String phoneNumber;
    private String applicantType;   // WITH_ENTRANCE / WITHOUT_ENTRANCE
    private String routeLabel;      // "CUET" / "Non-CUET", for display
    // REGULAR or LATE — surfaced so an institute can tell at a glance which
    // pool an applicant belongs to (LATE = submitted after the regular-pool
    // cutoff, only meant to be considered once regular rounds are done and
    // seats remain — manual allotment is exactly that mechanism).
    private String applicantPool;
    // Summary of this applicant's active preferences AT THIS INSTITUTE only,
    // e.g. "Pref 2: Major in English (DAY)". Full preference list (all
    // institutes) is fetched separately via the preferences detail endpoint.
    private String preferencesAtThisInstitute;
    // Human-readable status of this applicant's most recent seat_allotment
    // row, if any — e.g. "PENDING", "REJECTED", "UNATTENDED", "WITHDRAWN".
    // "Not Allotted" when no row exists at all. An applicant is never shown
    // here with status "ACCEPTED" (see findRegularSubmittedApplicantsForInstitute) —
    // that's the one status that removes them from this list entirely.
    private String allotmentStatus;

    // Populated whenever allotmentStatus is ACCEPTED: which institute,
    // programme, and shift the applicant is actually seated in. May be a
    // completely different institute than the one viewing this list — that's
    // the whole point (an applicant applies to several institutes, and only
    // one of them can end up with the accepted seat). The UI shows a "View
    // Allotment Details" button instead of "Allot This Applicant" whenever
    // these are set.
    private String acceptedElsewhereInstituteName;
    private String acceptedElsewhereProgrammeName;
    private String acceptedElsewhereShift;
}