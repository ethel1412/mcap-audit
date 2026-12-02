package nic.meg.mcap.utils;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

public final class PasswordGenerator {

	// No look-alike characters (0/O, 1/l/I) so temporary passwords are easy to type
	// correctly
	private static final String LOWERCASE_CHARS = "abcdefghijkmnopqrstuvwxyz"; // no 'l'
	private static final String UPPERCASE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ"; // no 'I', 'O'
	private static final String DIGITS = "23456789"; // no '0', '1'

	// MUST be the same special characters that SecurityConstants.PASSWORD_REGEX
	// allows
	private static final String SPECIAL_CHARS = "@$!%*?&";

	private static final String ALL_CHARS = LOWERCASE_CHARS + UPPERCASE_CHARS + DIGITS + SPECIAL_CHARS;

	private static final Pattern POLICY = Pattern.compile(SecurityConstants.PASSWORD_REGEX);
	private static final SecureRandom RANDOM = new SecureRandom();
	private static final int MAX_ATTEMPTS = 100;

	private PasswordGenerator() {
	}

	public static String generateRandomPassword(int length) {
		if (length < 8) {
			throw new IllegalArgumentException("Password length must be at least 8 characters for security.");
		}

		for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
			String candidate = buildCandidate(length);
			// Guarantee the temporary password satisfies the same policy users must follow
			if (POLICY.matcher(candidate).matches()) {
				return candidate;
			}
		}
		throw new IllegalStateException(
				"Could not generate a password matching PASSWORD_REGEX. Check that SPECIAL_CHARS and the length fit the regex.");
	}

	private static String buildCandidate(int length) {
		List<Character> chars = new ArrayList<>(length);

		// At least one of each required character type
		chars.add(randomChar(LOWERCASE_CHARS));
		chars.add(randomChar(UPPERCASE_CHARS));
		chars.add(randomChar(DIGITS));
		chars.add(randomChar(SPECIAL_CHARS));

		// Fill the rest from all pools
		for (int i = 4; i < length; i++) {
			chars.add(randomChar(ALL_CHARS));
		}

		// FIXED: shuffle with SecureRandom, not the default Random
		Collections.shuffle(chars, RANDOM);

		StringBuilder sb = new StringBuilder(length);
		for (char c : chars) {
			sb.append(c);
		}
		return sb.toString();
	}

	private static char randomChar(String pool) {
		return pool.charAt(RANDOM.nextInt(pool.length()));
	}
}