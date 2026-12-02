package nic.meg.mcap.services;

import java.io.IOException;
import java.util.Map;

public interface PdfGenerationService {
    byte[] generatePdfFromTemplate(String templateName, Map<String, Object> context) throws IOException;
    byte[] generateApplicationPdf(Long applicationId, String applicantNo) throws IOException;
    byte[] generateReceiptPdf(Long applicationId, String applicantNo) throws IOException;
    byte[] generateSeatFeeReceiptPdf(Long allotmentId, String applicantNo) throws IOException;

    /**
     * Institute-side variant: the caller (ManualAllotmentController /
     * InstituteDataController) has already verified the allotment belongs to
     * that institute, so this skips the applicant-ownership check the
     * applicant-facing overload does.
     */
    byte[] generateSeatFeeReceiptPdfForInstitute(Long allotmentId) throws IOException;
}