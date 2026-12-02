package nic.meg.mcap.services.impl;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

import org.modelmapper.ModelMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import nic.meg.mcap.dto.request.OTPRequestDTO;
import nic.meg.mcap.dto.response.SmsResponse;
import nic.meg.mcap.entities.Applicant;
import nic.meg.mcap.entities.LoginActivity;
import nic.meg.mcap.entities.User;
import nic.meg.mcap.enums.LoginType;
import nic.meg.mcap.enums.OtpPurpose;
import nic.meg.mcap.repositories.ApplicantRepository;
import nic.meg.mcap.repositories.LoginActivitieRepository;
import nic.meg.mcap.repositories.UserRepository;
import nic.meg.mcap.services.AuthenticationService;
import nic.meg.mcap.services.OtpService;
import nic.meg.mcap.utils.RSAUtil;
import nic.meg.mcap.utils.SecurityConstants;
import nic.meg.mcap.utils.Validator;

@Service
@RequiredArgsConstructor
public class AuthenticationServiceImpl implements AuthenticationService {

	@Autowired
	private UserRepository repository;

	@Autowired
	private ApplicantRepository applicantRepository;

	@Autowired
	private ModelMapper modelMapper;

	@Autowired
	private LoginActivitieRepository loginActivities;

	@Autowired
	private HttpServletRequest request;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private OtpService otpService;

	@Autowired
	private RSAUtil rsaUtil;

	private static final Logger log = LoggerFactory.getLogger(AuthenticationServiceImpl.class);

	// Kept only for the debug line below; no longer used to reject logins
	private static final Pattern PWD_PATTERN = Pattern.compile(SecurityConstants.PASSWORD_REGEX);

	@Override
	public UserDetails isValidUser(String username, String rawOrEncryptedPassword, String dob, LoginType loginType) {

		String submittedPassword;
		LocalDate parsedDob = null;
		User user;
		boolean isOTPRequired = false;

		OTPRequestDTO otpDTO = new OTPRequestDTO();
		otpDTO.setCountryCode("+91");
		otpDTO.setPurpose(OtpPurpose.APPLICANT_LOGIN);

		LoginActivity loginActivity = LoginActivity.builder().usernameAttempt(username)
				.ipAddress(request.getRemoteAddr()).build();

		log.warn("[LOGIN-DEBUG] ===== Login attempt: username='{}', loginType={}, dobSent={}, encryptedPwdLength={}",
				username, loginType, (dob != null && !dob.isBlank()),
				rawOrEncryptedPassword == null ? "null" : rawOrEncryptedPassword.length());

		try {
			// Step 1: Decrypt & parse (DOB optional)
			if (loginType == LoginType.STANDARD) {

				submittedPassword = rsaUtil.decrypt(rawOrEncryptedPassword);
				log.warn("[LOGIN-DEBUG] Step 1: password decrypted OK, length={}",
						submittedPassword == null ? "null" : submittedPassword.length());

				if (dob != null && !dob.isBlank()) {
					String decryptedDob = rsaUtil.decrypt(dob);
					try {
						parsedDob = LocalDate.parse(decryptedDob); // yyyy-MM-dd
						log.warn("[LOGIN-DEBUG] Step 1: DOB parsed OK");
					} catch (DateTimeParseException ex) {
						throw new BadCredentialsException("DOB not in yyyy-MM-dd format");
					}
				}

			} else {
				submittedPassword = rawOrEncryptedPassword;
			}

			if (submittedPassword == null || submittedPassword.isBlank()) {
				throw new BadCredentialsException("Password is empty after decryption");
			}

			// Step 2: Username validation
			boolean isEmail = Validator.isEmail(username);
			boolean isMobile = Validator.isMobile(username);
			boolean isValidUsername = Validator.isValidUsername(username);
			log.warn("[LOGIN-DEBUG] Step 2: isEmail={}, isMobile={}, isValidUsername={}", isEmail, isMobile,
					isValidUsername);

			if (!isEmail && !isMobile && !isValidUsername) {
				throw new BadCredentialsException("Username format rejected by Validator");
			}

			// Step 3: REMOVED as a blocker. Complexity is enforced when a password is SET,
			// not at login (it was rejecting correct temporary passwords). Logged for info
			// only.
			log.warn("[LOGIN-DEBUG] Step 3: password matches PASSWORD_REGEX = {} (info only, not blocking)",
					PWD_PATTERN.matcher(submittedPassword).matches());

			// Step 4: Fetch user
			if (isMobile) {

				log.warn("[LOGIN-DEBUG] Step 4: looking up APPLICANT by mobile");
				Applicant applicant;
				if (parsedDob != null) {
					applicant = applicantRepository.findByPhoneNumberAndDateOfBirth(username, parsedDob)
							.orElseThrow(() -> new BadCredentialsException("No applicant with this mobile + DOB"));
				} else {
					applicant = applicantRepository.findByPhoneNumber(username)
							.orElseThrow(() -> new BadCredentialsException("No applicant with this mobile"));
				}

				user = repository.findByUserId(applicant.getUser().getUserId())
						.orElseThrow(() -> new BadCredentialsException("Applicant has no user row"));

				user.setUsername(applicant.getApplicantNo());

			} else if (isEmail) {

				log.warn("[LOGIN-DEBUG] Step 4: looking up APPLICANT by email");
				Applicant applicant = (parsedDob != null)
						? applicantRepository.findByEmailAndDateOfBirth(username, parsedDob).orElse(null)
						: applicantRepository.findByEmail(username).orElse(null);

				if (applicant != null) {
					user = repository.findByUsername(applicant.getPhoneNumber())
							.orElseThrow(() -> new BadCredentialsException("Applicant has no user row"));
					user.setUsername(applicant.getApplicantNo());

				} else if (parsedDob == null) {
					// FIXED: not an applicant -> institute/staff account whose username is an email
					log.warn("[LOGIN-DEBUG] Step 4: no applicant, trying USERS table by email");
					user = repository.findByUsername(username)
							.orElseThrow(() -> new BadCredentialsException("No applicant or user with this email"));
					otpDTO.setPhoneNumber(user.getPhoneNumber());
					isOTPRequired = true;

				} else {
					throw new BadCredentialsException("No applicant with this email + DOB");
				}

			} else {

				log.warn("[LOGIN-DEBUG] Step 4: looking up USER by username");
				user = repository.findByUsername(username)
						.orElseThrow(() -> new BadCredentialsException("No user with this username"));
				otpDTO.setPhoneNumber(user.getPhoneNumber());
				isOTPRequired = true;
			}

			log.warn(
					"[LOGIN-DEBUG] Step 4: user found: userId={}, role={}, enabled={}, nonLocked={}, nonExpired={}, credNonExpired={}, passwordChangeRequired={}",
					user.getUserId(), user.getRole() != null ? user.getRole().getRoleName() : "null", user.isEnabled(),
					user.isAccountNonLocked(), user.isAccountNonExpired(), user.isCredentialsNonExpired(),
					user.isPasswordChangeRequired());

			// Step 5: Password match
			boolean matches = passwordEncoder.matches(submittedPassword, user.getPassword());
			log.warn("[LOGIN-DEBUG] Step 5: password matches stored hash = {}", matches);
			if (!matches) {
				throw new BadCredentialsException("Password does not match stored hash");
			}

			// Step 6: Account checks
			if (!user.isEnabled()) {
				throw new BadCredentialsException("Your account is pending administrator approval.");
			}

			if (!user.isAccountNonLocked() || !user.isAccountNonExpired() || !user.isCredentialsNonExpired()) {
				throw new BadCredentialsException("Account is disabled, locked, or expired.");
			}

			// Step 7: OTP only for ADMIN / CONTROLLER
			boolean otpRole = user.getAuthorities().stream()
					.anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_CONTROLLER".equals(a.getAuthority()));
			log.warn("[LOGIN-DEBUG] Step 7: authorities={}, otpRequired={}", user.getAuthorities(),
					isOTPRequired && otpRole);

			if (isOTPRequired && otpRole) {
				SmsResponse smsResponse = otpService.generateOtp(otpDTO);

				if (!smsResponse.getSuccess()) {
					throw new BadCredentialsException("OTP SMS failed: " + smsResponse.getMessage());
				}
			}

			// Success
			loginActivities.save(loginActivity.toBuilder().isSuccess(true).build());
			request.getSession().setAttribute("PENDING_LOGIN_USER", user.getUsername());
			request.getSession().setAttribute("PENDING_OTP_PHONE", otpDTO.getPhoneNumber());

			log.warn("[LOGIN-DEBUG] ===== SUCCESS for '{}'", username);
			return modelMapper.map(user, User.class);

		} catch (BadCredentialsException ex) {
			log.warn("[LOGIN-DEBUG] ===== FAILED for '{}': {}", username, ex.getMessage());
			loginActivities.save(loginActivity.toBuilder().isSuccess(false).build());
			throw ex;

		} catch (Exception ex) {
			log.error("[LOGIN-DEBUG] ===== ERROR for '{}': {}", username, ex.toString(), ex);
			loginActivities.save(loginActivity.toBuilder().isSuccess(false).build());
			throw new BadCredentialsException("Invalid credentials");
		}
	}

	@Override
	public Long getCurrentUserLoginActivityId() {

		var auth = SecurityContextHolder.getContext().getAuthentication();

		if (auth == null || !auth.isAuthenticated()) {
			throw new org.springframework.security.authentication.AuthenticationCredentialsNotFoundException(
					"User not authenticated");
		}

		final String currentUserName = auth.getName();

		User currentUser = repository.findByUsername(currentUserName)
				.orElseThrow(() -> new UsernameNotFoundException("Current user not found: " + currentUserName));

		return loginActivities.findByUser_UserIdOrderByTimeDesc(currentUser.getUserId()).stream().findFirst()
				.map(LoginActivity::getId).orElse(null);
	}
}