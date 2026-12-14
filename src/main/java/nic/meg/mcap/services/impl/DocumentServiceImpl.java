
package nic.meg.mcap.services.impl;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import jakarta.persistence.EntityNotFoundException;
import nic.meg.mcap.entities.AcademicRecord;
import nic.meg.mcap.entities.Applicant;
import nic.meg.mcap.entities.Application;
import nic.meg.mcap.entities.Document;
import nic.meg.mcap.enums.ProgrammeLevel;
import nic.meg.mcap.repositories.AcademicRecordRepository;
import nic.meg.mcap.repositories.ApplicantRepository;
import nic.meg.mcap.repositories.ApplicationRepository;
import nic.meg.mcap.repositories.DocumentRepository;
import nic.meg.mcap.services.DocumentService;
import nic.meg.mcap.utils.FileUploadValidator;
import nic.meg.mcap.utils.FileUploadValidator.ValidatedFile;

@Service
public class DocumentServiceImpl implements DocumentService {

    @Autowired
    private ApplicantRepository applicantRepository;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private AcademicRecordRepository academicRecordRepository;

    @Override
    @Transactional
    public Document saveDocument(
            MultipartFile file,
            String applicantNo,
            String documentType,
            Long applicationId) throws IOException {

        if (applicantNo == null || applicantNo.isBlank()) {
            throw new SecurityException("Applicant authentication is required.");
        }

        if (applicationId == null) {
            throw new IllegalArgumentException("Application ID is required.");
        }

        Applicant applicant = applicantRepository
                .findByApplicantNo(applicantNo)
                .orElseThrow(() ->
                        new EntityNotFoundException("Applicant not found."));

        Application application = applicationRepository
                .findById(applicationId)
                .orElseThrow(() ->
                        new EntityNotFoundException("Application not found."));

        if (application.getApplicant() == null
                || !applicantNo.equals(
                        application.getApplicant().getApplicantNo())) {
            throw new SecurityException(
                    "You are not authorized to upload documents for this application.");
        }

        Map<String, String> requiredTypes =
                getRequiredDocumentTypes(applicantNo, applicationId);

        if (documentType == null
                || !requiredTypes.containsKey(documentType)) {
            throw new IllegalArgumentException(
                    "This document type is not required for the selected application.");
        }

        ValidatedFile validated =
                FileUploadValidator.validate(file, documentType);

        Document doc = documentRepository
                .findByApplicantAndDocumentType(applicant, documentType)
                .orElse(new Document());

        doc.setApplicant(applicant);
        doc.setDocumentType(documentType);

        // Never use the client-supplied filename as a storage filename.
        // The original name is not needed for retrieval.
        doc.setFileName(
                UUID.randomUUID() + "." + validated.extension());

        doc.setFileType(validated.mimeType());
        doc.setFileContent(validated.content());

        return documentRepository.save(doc);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, String> getRequiredDocumentTypes(
            String applicantNo,
            Long applicationId) {

        Applicant applicant = applicantRepository
                .findByApplicantNo(applicantNo)
                .orElseThrow(() ->
                        new EntityNotFoundException(
                                "Applicant not found for number: " + applicantNo));

        Application currentApplication = applicationRepository
                .findById(applicationId)
                .orElseThrow(() ->
                        new EntityNotFoundException("Application not found"));

        if (currentApplication.getApplicant() == null
                || !currentApplication.getApplicant()
                        .getApplicantNo().equals(applicantNo)) {
            throw new SecurityException(
                    "Unauthorized access to application");
        }

        ProgrammeLevel applicationLevel = currentApplication
                .getAdmissionWindow()
                .getProgrammeLevel();

        Map<String, String> requiredDocTypes = new LinkedHashMap<>();

        requiredDocTypes.put("Photo", "Applicant Photo");
        requiredDocTypes.put("Signature", "Applicant Signature");
        requiredDocTypes.put("ClassX_Marksheet", "Class X Marksheet");

        List<AcademicRecord> academicRecords =
                academicRecordRepository.findByApplicantWithDetails(applicant);

        boolean classXIIMarksheetAdded = false;

        for (AcademicRecord record : academicRecords) {

            String qualLevel =
                    record.getQualificationLevel().toLowerCase();

            if (qualLevel.contains("class xii")
                    && !classXIIMarksheetAdded) {

                requiredDocTypes.put(
                        "ClassXII_Marksheet", "Class XII Marksheet");

                classXIIMarksheetAdded = true;

            } else if (qualLevel.contains("diploma")) {

                if (qualLevel.contains("pg")
                        || qualLevel.contains("post graduate")) {

                    requiredDocTypes.put(
                            "PG_Diploma_Certificate",
                            "Post Graduate Diploma Certificate/Marksheet");

                } else {

                    requiredDocTypes.put(
                            "Diploma_Certificate",
                            "Diploma Certificate/Marksheet");
                }

            } else if (qualLevel.contains("bachelor")
                    || qualLevel.contains("undergraduate")) {

                requiredDocTypes.put(
                        "UG_Marksheet",
                        "Undergraduate Marksheet/Degree");

            } else if (qualLevel.contains("master")
                    || qualLevel.contains("pg")) {

                requiredDocTypes.put(
                        "PG_Marksheet",
                        "Postgraduate Marksheet/Degree");

            } else if (qualLevel.contains("other")) {

                requiredDocTypes.put(
                        "Other_Certificate",
                        "Other Qualification Certificate");
            }
        }

        if (applicationLevel == ProgrammeLevel.PG
                && !requiredDocTypes.containsKey("UG_Marksheet")) {

            requiredDocTypes.put(
                    "UG_Marksheet",
                    "Undergraduate Marksheet/Degree");
        }

        if (applicant.getCommunityCategory() != null
                && "ST".equalsIgnoreCase(
                        applicant.getCommunityCategory()
                                .getCategoryCode().trim())) {

            requiredDocTypes.put(
                    "ST_Certificate", "ST Certificate");
        }

        if (Boolean.TRUE.equals(applicant.getHasDomicileCertificate())) {
            requiredDocTypes.put(
                    "Domicile_Certificate",
                    "Residential Proof Certificate");
        }

        if (Boolean.TRUE.equals(applicant.getIsDifferentlyAbled())) {
            requiredDocTypes.put(
                    "Differently_Abled_Certificate",
                    "Differently Abled Certificate");
        }

        if (Boolean.TRUE.equals(applicant.getHasNccCertificate())) {
            requiredDocTypes.put(
                    "NCC_Certificate", "NCC Certificate");
        }

        if (Boolean.TRUE.equals(applicant.getHasNssCertificate())) {
            requiredDocTypes.put(
                    "NSS_Certificate", "NSS Certificate");
        }

        if (Boolean.TRUE.equals(applicant.getHasBackwardAreaCertificate())) {
            requiredDocTypes.put(
                    "Backward_Area_Certificate",
                    "Backward Area Certificate");
        }

        if (Boolean.TRUE.equals(
                applicant.getHasAnyOtherRelevantCertificate())) {

            requiredDocTypes.put(
                    "Other_Relevant_Certificate",
                    "Any Other Relevant Certificate");
        }

        if (Boolean.TRUE.equals(applicant.getHasJeeScore())) {
            requiredDocTypes.put(
                    "JEE_Scorecard", "JEE (Main) Scorecard");
        }

        if (Boolean.TRUE.equals(applicant.getHasCuetScore())) {
            requiredDocTypes.put(
                    "CUET_Scorecard", "CUET Scorecard");
        }

        if (Boolean.TRUE.equals(applicant.getHasNetScore())) {
            requiredDocTypes.put(
                    "NET_Scorecard", "NET Scorecard");
        }

        if (Boolean.TRUE.equals(applicant.getHasGateScore())) {
            requiredDocTypes.put(
                    "GATE_Scorecard", "GATE Scorecard");
        }

        return requiredDocTypes;
    }

    @Override
    @Transactional(readOnly = true)
    public void validateAllRequiredDocumentsUploaded(
            String applicantNo,
            Long applicationId) {

        Map<String, String> required =
                getRequiredDocumentTypes(applicantNo, applicationId);

        List<Document> uploaded =
                getUploadedDocuments(applicantNo);

        Set<String> uploadedTypes = uploaded.stream()
                .map(Document::getDocumentType)
                .collect(Collectors.toSet());

        List<String> missingDocs = required.keySet().stream()
                .filter(type -> !uploadedTypes.contains(type))
                .map(required::get)
                .collect(Collectors.toList());

        if (!missingDocs.isEmpty()) {
            throw new IllegalStateException(
                    "Please upload all required documents. Missing: "
                            + String.join(", ", missingDocs));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Document> getDocumentById(Long documentId) {
        return documentRepository.findById(documentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Document> getUploadedDocuments(String applicantNo) {

        Applicant applicant = applicantRepository
                .findByApplicantNo(applicantNo)
                .orElseThrow(() ->
                        new EntityNotFoundException(
                                "Applicant not found: " + applicantNo));

        return documentRepository.findByApplicant(applicant);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Document> getDocumentByApplicantAndType(
            String applicantNo,
            String documentType) {

        Applicant applicant = applicantRepository
                .findByApplicantNo(applicantNo)
                .orElseThrow(() ->
                        new EntityNotFoundException(
                                "Applicant not found: " + applicantNo));

        return documentRepository.findByApplicantAndDocumentType(
                applicant, documentType);
    }

    @Override
    @Transactional
    public void deleteDocument(Long documentId, String applicantNo) {

        Document document = documentRepository.findById(documentId)
                .orElseThrow(() ->
                        new EntityNotFoundException("Document not found."));

        if (!document.getApplicant().getApplicantNo()
                .equals(applicantNo)) {

            throw new SecurityException(
                    "You do not have permission to delete this document.");
        }

        documentRepository.delete(document);
    }
}
