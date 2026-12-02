package nic.meg.mcap.repositories;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import nic.meg.mcap.entities.Application;
import nic.meg.mcap.enums.ApplicantType;
import nic.meg.mcap.enums.ApplicationPool;

public interface ApplicationRepository extends JpaRepository<Application, Long> {

    @Query("""
			    SELECT a
			    FROM Application a
			    JOIN FETCH a.applicant
			    JOIN FETCH a.admissionWindow aw
			    LEFT JOIN FETCH aw.stream
			    LEFT JOIN FETCH aw.admissionWindowProgrammes awc
			    LEFT JOIN FETCH awc.programme
			    WHERE a.applicationId = :applicationId
			""")
    Optional<Application> findByIdWithDetails(@Param("applicationId") Long applicationId);

    // Find all applications by admission window and status
    List<Application> findByAdmissionWindow_AdmissionIdAndApplicationStatus(Short windowId, String status);

    // Ownership-only lookup: find ANY application for this window belonging to this applicant
    // (no status filter — used to verify ownership before checking payment/submission state)
    Optional<Application> findByAdmissionWindow_AdmissionIdAndApplicant_ApplicantNo(
            Short admissionWindowId, String applicantNo);

    // Find applications for specific programme
    List<Application> findByAdmissionWindow_AdmissionIdAndAdmissionWindow_AdmissionWindowProgrammes_Programme_ProgrammeIdAndApplicationStatus(
            Short windowId, Short programmeId, String status);

    // Count REGULAR-pool submitted applications for a given window + programme.
    // Used by countApplicantsForUG/PG to produce a totalComplete figure that is
    // consistent with the eligible count (which also excludes LATE applicants).
    @Query("""
			    SELECT COUNT(DISTINCT a)
			    FROM Application a
			    JOIN a.admissionWindow aw
			    JOIN aw.admissionWindowProgrammes awc
			    WHERE aw.admissionId = :windowId
			      AND awc.programme.programmeId = :programmeId
			      AND a.applicationStatus = 'SUBMITTED'
			      AND a.applicantPool = 'REGULAR'
			""")
    int countRegularSubmittedByWindowAndProgramme(@Param("windowId") Short windowId,
                                                  @Param("programmeId") Short programmeId);

    // Only REGULAR-pool applicants are eligible for regular admission rounds.
    // LATE applicants (submitted after the window's original end date but before
    // the extended end date) are excluded here, which propagates the restriction
    // automatically to merit list generation and seat allotment.
    @Query("""
			    SELECT DISTINCT a
			    FROM Application a
			    JOIN a.admissionWindow aw
			    JOIN EligibilityResult er ON er.application = a
			    JOIN ApplicantProgrammePreference appPref ON appPref.application = a
			    WHERE aw.admissionId = :windowId
			      AND er.programme.programmeId = :programmeId
			      AND appPref.programmeOffered.programme.programmeId = :programmeId
			      AND appPref.isActive = true
			      AND a.applicationStatus = 'SUBMITTED'
			      AND a.applicantType = :applicantType
			      AND a.applicantPool = 'REGULAR'
			      AND (
			            (:applicantType = nic.meg.mcap.enums.ApplicantType.WITH_ENTRANCE AND er.isEligibleCuet = true)
			         OR (:applicantType = nic.meg.mcap.enums.ApplicantType.WITHOUT_ENTRANCE AND er.isEligibleNonCuet = true)
			      )
			""")
    List<Application> findEligibleByWindowProgrammeAndApplicantType(@Param("windowId") Short windowId,
                                                                    @Param("programmeId") Short programmeId, @Param("applicantType") ApplicantType applicantType);

    // CARRYOVER: CUET (WITH_ENTRANCE) applicants who went through CUET counselling but never
    // ACCEPTED a seat in ANY CUET-round phase for this window+programme. Per admission policy,
    // once all CUET rounds are done (enforced by AdmissionRouteGuard.assertNonCuetAllowed before
    // this is ever called), these applicants must be folded into Non-CUET Phase 1 so they still
    // get a shot at a seat instead of being silently dropped from the process.
    //
    // Uses the exact same eligibility/preference/pool conditions as
    // findEligibleByWindowProgrammeAndApplicantType, but forces applicantType = WITH_ENTRANCE
    // and adds the "never accepted in CUET" exclusion.
    @Query("""
			    SELECT DISTINCT a
			    FROM Application a
			    JOIN a.admissionWindow aw
			    JOIN EligibilityResult er ON er.application = a
			    JOIN ApplicantProgrammePreference appPref ON appPref.application = a
			    WHERE aw.admissionId = :windowId
			      AND er.programme.programmeId = :programmeId
			      AND appPref.programmeOffered.programme.programmeId = :programmeId
			      AND appPref.isActive = true
			      AND a.applicationStatus = 'SUBMITTED'
			      AND er.isEligibleNonCuet = true
			      AND a.applicantType = nic.meg.mcap.enums.ApplicantType.WITH_ENTRANCE
			      AND a.applicantPool = 'REGULAR'
			      AND NOT EXISTS (
			          SELECT 1 FROM SeatAllotment sa
			          WHERE sa.application = a
			            AND sa.admissionWindow.admissionId = :windowId
			            AND sa.roundType = 'CUET'
			            AND sa.status = nic.meg.mcap.enums.AllotmentStatus.ACCEPTED
			      )
			""")
    List<Application> findUnallottedCuetCarryoverCandidates(@Param("windowId") Short windowId,
                                                            @Param("programmeId") Short programmeId);

    Optional<Application> findByApplicationNo(String applicationNo);

    Optional<Application> findByTransactionId(String transactionId);

    // =========================================================================
    // MANUAL ALLOTMENT: every SUBMITTED applicant (any applicantType) in
    // either the REGULAR or LATE pool who has listed this institute among
    // their active preferences — INCLUDING those already ACCEPTED (anywhere,
    // by any institute). The UI is what decides what to do with an ACCEPTED
    // applicant (show where they're allotted instead of an Allot button) —
    // this query itself no longer excludes anyone by status. LATE applicants
    // (submitted after the regular-pool cutoff) are included here since
    // manual allotment is exactly the mechanism institutes use to place them
    // against remaining vacant seats once regular rounds are done.
    // Eligibility is intentionally NOT checked here either — per admin
    // decision, every SUBMITTED applicant who paid the application fee
    // should be visible to the institute for manual review, regardless of
    // computed eligibility.
    //
    // All three filters (name, programmeOfferedId, shift) are optional — pass
    // null to skip that filter entirely.
    @Query("""
                SELECT DISTINCT a
                FROM Application a
                JOIN a.applicant ap
                JOIN ApplicantProgrammePreference pref ON pref.application = a
                JOIN pref.programmeOffered po
                WHERE a.applicationStatus = 'SUBMITTED'
                  AND a.applicantPool IN ('REGULAR', 'LATE')
                  AND a.applicantType = :applicantType
                  AND pref.isActive = true
                  AND po.instituteDepartment.institute.instituteId = :instituteId
                  AND (:name IS NULL
                       OR LOWER(ap.firstName) LIKE LOWER(CONCAT('%', CAST(:name AS string), '%'))
                       OR LOWER(ap.lastName) LIKE LOWER(CONCAT('%', CAST(:name AS string), '%'))
                       OR LOWER(a.applicationNo) LIKE LOWER(CONCAT('%', CAST(:name AS string), '%')))
                  AND (:programmeOfferedId IS NULL OR po.programmeOfferedId = :programmeOfferedId)
                  AND (:shift IS NULL OR po.shift = :shift)
            """)
    List<Application> findRegularSubmittedApplicantsForInstitute(
            @Param("instituteId") Short instituteId,
            @Param("applicantType") ApplicantType applicantType,
            @Param("name") String name,
            @Param("programmeOfferedId") Integer programmeOfferedId,
            @Param("shift") nic.meg.mcap.enums.Shift shift);

    // =========================================================================
    // ADMIN ADMISSION ANALYTICS DASHBOARD
    // =========================================================================

    /**
     * One row, system-wide, over every SUBMITTED application: how many are
     * REGULAR/LATE, CUET/Non-CUET, and — based on each application's single
     * most recent seat_allotment row (latest_status CTE below) — how many
     * are currently ACCEPTED, still PENDING/PENDING_VERIFICATION, awaiting a
     * SLIDE_UP decision, self-REJECTED, INSTITUTE_REJECTED, UNATTENDED
     * (offer lapsed unanswered), or NOT_ALLOTTED (no seat_allotment row at
     * all — never even matched/offered). manualAcceptedCount and
     * everSlideUpCount are separate lifetime signals: the former counts
     * ACCEPTED seats that came from institute manual allotment specifically
     * (vs the automated engine); the latter counts anyone who EVER held a
     * SLIDE_UP row, even if their current status has since moved on.
     */
    @Query(value = """
                WITH latest_status AS (
                    SELECT DISTINCT ON (sa.application_id) sa.application_id, sa.status, sa.allotment_source
                    FROM mcap.seat_allotment sa
                    ORDER BY sa.application_id, sa.id DESC
                )
                SELECT
                    COUNT(*) AS totalSubmitted,
                    COUNT(*) FILTER (WHERE a.applicant_pool = 'REGULAR') AS regularCount,
                    COUNT(*) FILTER (WHERE a.applicant_pool = 'LATE') AS lateCount,
                    COUNT(*) FILTER (WHERE a.applicant_type = 'WITH_ENTRANCE') AS cuetCount,
                    COUNT(*) FILTER (WHERE a.applicant_type = 'WITHOUT_ENTRANCE') AS nonCuetCount,
                    COUNT(*) FILTER (WHERE ls.status = 'ACCEPTED') AS acceptedCount,
                    COUNT(*) FILTER (WHERE ls.status IN ('PENDING','PENDING_VERIFICATION')) AS pendingCount,
                    COUNT(*) FILTER (WHERE ls.status = 'SLIDE_UP') AS slideUpPendingCount,
                    COUNT(*) FILTER (WHERE ls.status = 'REJECTED') AS selfRejectedCount,
                    COUNT(*) FILTER (WHERE ls.status = 'INSTITUTE_REJECTED') AS instituteRejectedCount,
                    COUNT(*) FILTER (WHERE ls.status = 'UNATTENDED') AS unattendedCount,
                    COUNT(*) FILTER (WHERE ls.application_id IS NULL) AS notAllottedCount,
                    COUNT(*) FILTER (WHERE ls.allotment_source = 'MANUAL' AND ls.status = 'ACCEPTED') AS manualAcceptedCount,
                    (SELECT COUNT(DISTINCT sa.application_id) FROM mcap.seat_allotment sa
                        JOIN mcap.application a2 ON a2.application_id = sa.application_id
                        WHERE sa.status = 'SLIDE_UP' AND a2.application_status = 'SUBMITTED') AS everSlideUpCount,
                    (SELECT COALESCE(SUM(sm.total_seats), 0) FROM mcap.seat_matrix sm) AS totalSeats
                FROM mcap.application a
                LEFT JOIN latest_status ls ON ls.application_id = a.application_id
                WHERE a.application_status = 'SUBMITTED'
            """, nativeQuery = true)
    AdmissionOverviewProjection getAdmissionOverview();

    interface AdmissionOverviewProjection {
        Long getTotalSubmitted();
        Long getRegularCount();
        Long getLateCount();
        Long getCuetCount();
        Long getNonCuetCount();
        Long getAcceptedCount();
        Long getPendingCount();
        Long getSlideUpPendingCount();
        Long getSelfRejectedCount();
        Long getInstituteRejectedCount();
        Long getUnattendedCount();
        Long getNotAllottedCount();
        Long getManualAcceptedCount();
        Long getEverSlideUpCount();
        Long getTotalSeats();
    }

    /**
     * Applicant-level detail rows for one analytics category (see
     * AdminAdmissionAnalyticsController for the category list) — powers both
     * the dashboard's drill-down modal and its CSV export, same query for
     * both so they can never disagree. Exactly one of the (:category = '...')
     * branches matches per call.
     */
    @Query(value = """
                WITH latest_status AS (
                    SELECT DISTINCT ON (sa.application_id) sa.application_id, sa.status, sa.allotment_source, sa.programme_offered_id
                    FROM mcap.seat_allotment sa
                    ORDER BY sa.application_id, sa.id DESC
                )
                SELECT
                    a.application_no AS applicationNo,
                    ap.applicant_no AS applicantNo,
                    TRIM(BOTH ' ' FROM ap.first_name || ' ' || COALESCE(ap.middle_name || ' ', '') || ap.last_name) AS fullName,
                    ap.phone_number AS phoneNumber,
                    a.applicant_pool AS applicantPool,
                    a.applicant_type AS applicantType,
                    COALESCE(ls.status, 'NOT_ALLOTTED') AS allotmentStatus,
                    ls.allotment_source AS allotmentSource,
                    i.institute_name AS instituteName,
                    p.programme_name AS programmeName,
                    po.shift AS shift
                FROM mcap.application a
                JOIN mcap.applicant ap ON ap.applicant_id = a.applicant_id
                LEFT JOIN latest_status ls ON ls.application_id = a.application_id
                LEFT JOIN mcap.programme_offered po ON po.programme_offered_id = ls.programme_offered_id
                LEFT JOIN mcap.programme p ON p.programme_id = po.programme_id
                LEFT JOIN mcap.institute_department idpt ON idpt.institute_department_id = po.institute_department_id
                LEFT JOIN mcap.institute i ON i.institute_id = idpt.institute_id
                WHERE a.application_status = 'SUBMITTED'
                  AND (
                        (:category = 'ALL')
                     OR (:category = 'REGULAR' AND a.applicant_pool = 'REGULAR')
                     OR (:category = 'LATE' AND a.applicant_pool = 'LATE')
                     OR (:category = 'CUET' AND a.applicant_type = 'WITH_ENTRANCE')
                     OR (:category = 'NON_CUET' AND a.applicant_type = 'WITHOUT_ENTRANCE')
                     OR (:category = 'ACCEPTED' AND ls.status = 'ACCEPTED')
                     OR (:category = 'PENDING' AND ls.status IN ('PENDING','PENDING_VERIFICATION'))
                     OR (:category = 'SLIDE_UP_PENDING' AND ls.status = 'SLIDE_UP')
                     OR (:category = 'SELF_REJECTED' AND ls.status = 'REJECTED')
                     OR (:category = 'INSTITUTE_REJECTED' AND ls.status = 'INSTITUTE_REJECTED')
                     OR (:category = 'UNATTENDED' AND ls.status = 'UNATTENDED')
                     OR (:category = 'NOT_ALLOTTED' AND ls.application_id IS NULL)
                     OR (:category = 'MANUAL_ACCEPTED' AND ls.allotment_source = 'MANUAL' AND ls.status = 'ACCEPTED')
                     OR (:category = 'EVER_SLIDE_UP' AND EXISTS (
                            SELECT 1 FROM mcap.seat_allotment sa3
                            WHERE sa3.application_id = a.application_id AND sa3.status = 'SLIDE_UP'
                         ))
                  )
                ORDER BY ap.applicant_no
            """, nativeQuery = true)
    List<AdmissionBreakdownProjection> getAdmissionBreakdown(@Param("category") String category);

    interface AdmissionBreakdownProjection {
        String getApplicationNo();
        String getApplicantNo();
        String getFullName();
        String getPhoneNumber();
        String getApplicantPool();
        String getApplicantType();
        String getAllotmentStatus();
        String getAllotmentSource();
        String getInstituteName();
        String getProgrammeName();
        String getShift();
    }
}