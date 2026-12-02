package nic.meg.mcap.dto.response;

import java.time.LocalDate;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

/**
 * Read-only "Personal Details" view for the institute's unallotted-applicant
 * screen. Unlike PersonalDetailsRequestDTO (which holds raw master-data
 * codes because it doubles as the applicant's own edit-form payload), every
 * lookup field here is pre-resolved to its human-readable name — an
 * institute reviewer should never have to go look up what "ST" or "356"
 * means.
 */
@Getter
@Setter
@Builder
public class UnallottedPersonalDetailsDTO {
    private String firstName;
    private String middleName;
    private String lastName;
    private LocalDate dateOfBirth;
    private String gender;
    private String communityCategory;
    private String countryPhoneCode;
    private String phoneNumber;
    private String email;
    private String maritalStatus;
    private String religion;
    private String countryOfOrigin;

    private String fatherName;
    private String motherName;
    private String guardianPrefix;
    private String guardianName;
    private String guardianRelationship;

    private AddressDTO permanentAddress;
    private AddressDTO communicationAddress;

    private Boolean hasDomicileCertificate;
    private Boolean isDifferentlyAbled;
    private Boolean hasNccCertificate;
    private Boolean hasNssCertificate;
    private Boolean hasBackwardAreaCertificate;
    private Boolean hasAnyOtherRelevantCertificate;

    @Getter
    @Setter
    @Builder
    public static class AddressDTO {
        private String addressLine1;
        private String addressLine2;
        private String pincode;
        private String state;
        private String district;
        private String townVillage;
    }
}