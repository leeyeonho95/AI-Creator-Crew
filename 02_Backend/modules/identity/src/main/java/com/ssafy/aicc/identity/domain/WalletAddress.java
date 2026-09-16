package com.ssafy.aicc.identity.domain;

import java.util.Locale;
import java.util.regex.Pattern;

public final class WalletAddress {

	private static final Pattern FORMAT = Pattern.compile("^0x[0-9a-fA-F]{40}$");

	private WalletAddress() {
	}

	public static String normalize(String value) {
		if (value == null || !FORMAT.matcher(value).matches()) {
			throw new IllegalArgumentException("wallet address must be a 0x-prefixed 20-byte hex string");
		}
		return value.toLowerCase(Locale.ROOT);
	}
}
