
package nic.meg.mcap.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import nic.meg.mcap.dto.request.ApplicantDTO;
import nic.meg.mcap.dto.request.RegistrationFormDTO;

public class PhoneNumberValidator
        implements ConstraintValidator<ValidPhoneNumber, Object> {

    @Override
    public boolean isValid(
            Object dto,
            ConstraintValidatorContext context) {

        if (dto == null) {
            return true;
        }

        String phoneCode;
        String phoneNumber;

        if (dto instanceof RegistrationFormDTO formDTO) {
            phoneCode = formDTO.getCountryPhoneCode();
            phoneNumber = formDTO.getPhoneNumber();

        } else if (dto instanceof ApplicantDTO applicantDTO) {
            phoneCode = applicantDTO.getCountryPhoneCode();
            phoneNumber = applicantDTO.getPhoneNumber();

        } else {
            return true;
        }

        // Field-level @NotBlank constraints handle missing values.
        if (phoneCode == null || phoneNumber == null
                || phoneCode.isBlank() || phoneNumber.isBlank()) {
            return true;
        }

        if ("+91".equals(phoneCode)) {
            return phoneNumber.matches("^[0-9]{10}$");
        }

        return phoneNumber.matches("^[0-9]{5,15}$");
    }
}
