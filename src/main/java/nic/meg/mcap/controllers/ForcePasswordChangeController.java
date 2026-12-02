package nic.meg.mcap.controllers;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import lombok.RequiredArgsConstructor;
import nic.meg.mcap.dto.request.ForcePasswordChangeRequestDTO;
import nic.meg.mcap.entities.User;
import nic.meg.mcap.repositories.UserRepository;
import nic.meg.mcap.security.ForcePasswordChangeFilter;
import nic.meg.mcap.services.UserService;

@Controller
@RequiredArgsConstructor
public class ForcePasswordChangeController {

	private final UserService userService;
	private final UserRepository userRepository;

	@GetMapping(ForcePasswordChangeFilter.CHANGE_URL)
	public String showPage() {
		return "force-change-password";
	}

	@PostMapping(ForcePasswordChangeFilter.CHANGE_URL)
	public String submit(@ModelAttribute ForcePasswordChangeRequestDTO dto,
			@RequestParam(value = "confirmPassword", required = false) String confirmPassword,
			RedirectAttributes redirectAttrs) {

		if (dto.getNewPassword() == null || !dto.getNewPassword().equals(confirmPassword)) {
			redirectAttrs.addFlashAttribute("errorMessage", "Passwords do not match.");
			return "redirect:" + ForcePasswordChangeFilter.CHANGE_URL;
		}

		Authentication auth = SecurityContextHolder.getContext().getAuthentication();

		// Load fresh from DB: the session principal is a copy made at login
		User user = userRepository.findByUsername(auth.getName())
				.orElseThrow(() -> new UsernameNotFoundException("User not found"));

		try {
			userService.forceChangePassword(dto, user);
		} catch (BadCredentialsException e) {
			redirectAttrs.addFlashAttribute("errorMessage", e.getMessage());
			return "redirect:" + ForcePasswordChangeFilter.CHANGE_URL;
		}

		// Clear the flag on the logged-in principal too, so the filter stops redirecting
		if (auth.getPrincipal() instanceof User principal) {
			principal.setPasswordChangeRequired(false);
		}

		redirectAttrs.addFlashAttribute("successMessage", "Password changed successfully.");
		return "redirect:/institute-dashboard";
	}
}
