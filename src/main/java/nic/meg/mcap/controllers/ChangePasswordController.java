package nic.meg.mcap.controllers;

import java.security.Principal;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.validation.Valid;
import nic.meg.mcap.dto.request.ForcePasswordChangeRequestDTO;
import nic.meg.mcap.dto.request.ResetPasswordDTO;
import nic.meg.mcap.entities.User;
import nic.meg.mcap.repositories.UserRepository;
import nic.meg.mcap.utils.RSAUtil;
import nic.meg.mcap.utils.SecurityConstants;

@Controller
public class ChangePasswordController {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RSAUtil rsaUtil;

    @GetMapping("/change-password-form")
    public String showChangePasswordForm(
            Model model,
            Principal principal) {

        if (principal == null) {
            return "redirect:/login";
        }

        String username = principal.getName();

        model.addAttribute("username", username);

        model.addAttribute(
                "forcePasswordChangeRequestDTO",
                new ForcePasswordChangeRequestDTO());

        return "change-password-form";
    }

    @PostMapping("/change-password-form")
    public String forceChangePassword(
            @ModelAttribute("forcePasswordChangeRequestDTO")
            @Valid ForcePasswordChangeRequestDTO dto,
            BindingResult result,
            Principal principal,
            RedirectAttributes redirectAttributes,
            Model model) {

        if (principal == null) {
            return "redirect:/login";
        }

        String username = principal.getName();

        Optional<User> userOpt =
                userRepository.findByUsername(username);

        if (userOpt.isEmpty()) {

            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    "User not found.");

            return "redirect:/login";
        }

        User user = userOpt.get();

        if (result.hasErrors()) {

            model.addAttribute("username", username);

            model.addAttribute(
                    "forcePasswordChangeRequestDTO",
                    dto);

            return "change-password-form";
        }

        String decryptedNewPassword;
        String decryptedConfirmPassword;

        try {

            decryptedNewPassword =
                    rsaUtil.decrypt(dto.getNewPassword());

            decryptedConfirmPassword =
                    rsaUtil.decrypt(dto.getConfirmPassword());

        } catch (
                javax.crypto.BadPaddingException
                | javax.crypto.IllegalBlockSizeException e) {

            result.reject(
                    "password.invalid",
                    "Invalid encrypted password data.");

            return "change-password-form";

        } catch (java.security.GeneralSecurityException e) {

            result.reject(
                    "password.decrypt.error",
                    "Encryption error. Please try again.");

            return "change-password-form";
        }

        if (!decryptedNewPassword.equals(decryptedConfirmPassword)) {

            model.addAttribute("username", username);

            model.addAttribute(
                    "passwordMismatchError",
                    "New password and confirmation do not match.");

            model.addAttribute(
                    "forcePasswordChangeRequestDTO",
                    dto);

            return "change-password-form";
        }

        if (!decryptedNewPassword.matches(
                SecurityConstants.PASSWORD_REGEX)) {

            model.addAttribute("username", username);

            model.addAttribute(
                    "passwordError",
                    "Password must include uppercase, lowercase, digit and special character, contain no spaces, and be at least 8 characters.");

            return "change-password-form";
        }

        user.setPassword(
                passwordEncoder.encode(decryptedNewPassword));

        user.setPasswordChangeRequired(false);
        user.setTempPlaintextPassword(null);

        userRepository.save(user);

        Authentication newAuthentication =
                new UsernamePasswordAuthenticationToken(
                        user,
                        null,
                        user.getAuthorities());

        SecurityContextHolder.getContext()
                .setAuthentication(newAuthentication);

        redirectAttributes.addFlashAttribute(
                "successMessage",
                "Your password has been changed successfully.");

        String roleName = user.getRole().getRoleName();

        if ("INSTITUTE".equals(roleName)) {
            return "redirect:/institute-dashboard";
        } else if ("ADMIN".equals(roleName)) {
            return "redirect:/admin/dashboard";
        } else if ("APPLICANT".equals(roleName)) {
            return "redirect:/applicant/dashboard";
        }

        return "redirect:/";
    }

    @GetMapping("/reset-password")
    public String showResetPasswordPage(Model model) {

        model.addAttribute(
                "resetPasswordDTO",
                new ResetPasswordDTO());

        return "applicant/reset-password";
    }
}