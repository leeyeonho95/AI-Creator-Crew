package com.ssafy.aicc.identity.application;

import com.ssafy.aicc.identity.domain.AuthProvider;

public record AuthenticatedExternalIdentity(
		AuthProvider provider,
		String providerUserId,
		String providerEmail,
		String providerDisplayName
) {

	private static final int MAX_PROVIDER_USER_ID_LENGTH = 255;
	private static final int MAX_EMAIL_LENGTH = 255;
	private static final int MAX_DISPLAY_NAME_LENGTH = 255;

	public AuthenticatedExternalIdentity(AuthProvider provider, String providerUserId, String providerEmail) {
		this(provider, providerUserId, providerEmail, null);
	}

	public AuthenticatedExternalIdentity {
		if (provider == null) {
			throw new IllegalArgumentException("provider must not be null");
		}
		providerUserId = normalizeRequired(providerUserId, "providerUserId", MAX_PROVIDER_USER_ID_LENGTH);
		providerEmail = normalizeOptional(providerEmail, "providerEmail", MAX_EMAIL_LENGTH);
		providerDisplayName = normalizeOptional(providerDisplayName, "providerDisplayName", MAX_DISPLAY_NAME_LENGTH);
	}

	private static String normalizeRequired(String value, String fieldName, int maxLength) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(fieldName + " must not be blank");
		}
		return normalizeLength(value, fieldName, maxLength);
	}

	private static String normalizeOptional(String value, String fieldName, int maxLength) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return normalizeLength(value, fieldName, maxLength);
	}

	private static String normalizeLength(String value, String fieldName, int maxLength) {
		String normalized = value.trim();
		if (normalized.length() > maxLength) {
			throw new IllegalArgumentException(fieldName + " must not exceed " + maxLength + " characters");
		}
		return normalized;
	}
}
