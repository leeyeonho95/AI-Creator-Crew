package com.ssafy.aicc.artwork.service;

import java.util.HexFormat;

import org.bouncycastle.jcajce.provider.digest.Keccak;

public final class EthereumKeccak256 {

	private EthereumKeccak256() {
	}

	public static String hash(byte[] bytes) {
		if (bytes == null) {
			throw new IllegalArgumentException("bytes must not be null");
		}
		return HexFormat.of().formatHex(new Keccak.Digest256().digest(bytes));
	}
}
