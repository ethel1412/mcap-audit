package nic.meg.mcap.dto.response;

import java.math.BigDecimal;
import java.util.List;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

/**
 * Read-only "Academic Details" view for the institute's unallotted-applicant
 * screen. Deliberately narrower than the full AcademicDetailsDTO used by the
 * applicant's own edit form: only the applicant's latest qualification and
 * CUET score are relevant here — JEE/GATE/NET scores are not shown, since
 * they have no bearing on a manual seat allotment decision.
 */
@Getter
@Setter
@Builder
public class UnallottedAcademicDetailsDTO {
    private Long applicationId;

    private List<LatestQualificationDTO> latestQualifications;
    private CuetScoreSummaryDTO cuetScore; // null if the applicant has no CUET score on file

    @Getter
    @Setter
    @Builder
    public static class LatestQualificationDTO {
        private String qualificationLevel;
        private String boardOrUniversity;
        private String schoolOrCollege;
        private String streamOrMajor;
        private String dateOfPassing;
        private Double percentage;
    }

    @Getter
    @Setter
    @Builder
    public static class CuetScoreSummaryDTO {
        private String applicationNumber;
        private Integer yearOfExam;
        private String rollNumber;
        private List<CuetSubjectScoreSummaryDTO> subjectScores;
    }

    @Getter
    @Setter
    @Builder
    public static class CuetSubjectScoreSummaryDTO {
        private String subjectName;
        private BigDecimal score;
        private BigDecimal percentile;
    }
}