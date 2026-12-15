
package nic.meg.mcap.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;
import nic.meg.mcap.validation.ValidPhoneNumber;

@Data
@ValidPhoneNumber
public class RegistrationFormDTO {

    @NotBlank(message = "First Name is required")
    @Size(max = 255, message = "First Name cannot exceed 255 characters")
    private String firstName;

    @Size(max = 255, message = "Middle Name cannot exceed 255 characters")
    private String middleName;

    @NotBlank(message = "Last Name is required")
    @Size(max = 255, message = "Last Name cannot exceed 255 characters")
    private String lastName;

    @NotBlank(message = "Country code is required")
    private String countryPhoneCode;

    @NotBlank(message = "Phone number is required")
    private String phoneNumber;

    @NotBlank(message = "Date of Birth is required")
    private String dateOfBirth;

    @NotBlank(message = "Email is required")
    @Email(message = "Enter a valid email address")
    @Size(max = 255, message = "Email cannot exceed 255 characters")
    private String email;

    @NotBlank(message = "Gender is required")
    private String genderCode;

    @NotBlank(message = "Password is required")
    private String password;

    @NotBlank(message = "Captcha is required")
    private String captcha;
}
