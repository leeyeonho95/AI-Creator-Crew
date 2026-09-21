package com.ssafy.aicc.blockchain.application;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;

record WorkRegistrationPayload(
		long artworkId,
		int styleId,
		String contentHash,
		String metadataHash,
		String origin,
		String creatorAddress,
		String metadataUri,
		String requestId,
		String canonicalPayload,
		String payloadHash
) {
	private static final String PAYLOAD_VERSION = "v1";
	private static final Pattern HASH = Pattern.compile("^[0-9a-f]{64}$");
	private static final Pattern WALLET_ADDRESS = Pattern.compile("^0x[0-9a-fA-F]{40}$");
	private static final Set<String> ORIGINS = Set.of("generated", "uploaded");

	static WorkRegistrationPayload create(WorkRegistrationCommand command) {
		if (command == null || command.artworkId() <= 0) {
			throw new IllegalArgumentException("artworkId must be greater than zero");
		}
		if (command.styleId() < 0 || command.styleId() > 255) {
			throw new IllegalArgumentException("styleId must be between 0 and 255");
		}
		String contentHash = normalizeHash(command.contentHash(), "contentHash");
		String metadataHash = normalizeHash(command.metadataHash(), "metadataHash");
		String origin = requireOrigin(command.origin());
		String creatorAddress = normalizeWallet(command.creatorAddress());
		String metadataUri = requireMetadataUri(command.metadataUri());
		String requestId = "work:register:" + command.artworkId();
		String canonical = String.join("|",
				BlockchainRequestType.WORK_REGISTRATION.name(), PAYLOAD_VERSION,
				Long.toString(command.artworkId()), Integer.toString(command.styleId()),
				contentHash, metadataHash, origin, creatorAddress, metadataUri);
		return new WorkRegistrationPayload(
				command.artworkId(), command.styleId(), contentHash, metadataHash, origin,
				creatorAddress, metadataUri, requestId, canonical, sha256(canonical));
	}

	static WorkRegistrationPayload verify(BlockchainRequest request, WorkRegistrationCommand command) {
		WorkRegistrationPayload expected = create(command);
		if (request.getRequestType() != BlockchainRequestType.WORK_REGISTRATION
				|| request.getReferenceType() != BlockchainReferenceType.ARTWORK
				|| !Long.toString(expected.artworkId()).equals(request.getReferenceId())
				|| !expected.requestId().equals(request.getRequestId())
				|| !expected.canonicalPayload().equals(request.getCanonicalPayload())
				|| !expected.payloadHash().equals(request.getPayloadHash())) {
			throw new BlockchainIdempotencyConflictException();
		}
		return expected;
	}

	static WorkRegistrationPayload verify(BlockchainRequest request) {
		String[] values = request.getCanonicalPayload().split("\\|", 9);
		if (values.length != 9
				|| !BlockchainRequestType.WORK_REGISTRATION.name().equals(values[0])
				|| !PAYLOAD_VERSION.equals(values[1])) {
			throw new BlockchainIdempotencyConflictException();
		}
		try {
			return verify(request, new WorkRegistrationCommand(
					Long.parseLong(values[2]), Integer.parseInt(values[3]), values[4], values[5],
					values[6], values[7], values[8]));
		} catch (IllegalArgumentException exception) {
			throw new BlockchainIdempotencyConflictException();
		}
	}

	private static String normalizeHash(String value, String field) {
		String normalized = value == null ? "" : value.toLowerCase(Locale.ROOT);
		if (!HASH.matcher(normalized).matches()) {
			throw new IllegalArgumentException(field + " must be 64 hexadecimal characters without 0x");
		}
		return normalized;
	}

	private static String requireOrigin(String value) {
		String normalized = value == null ? "" : value.toLowerCase(Locale.ROOT);
		if (!ORIGINS.contains(normalized)) throw new IllegalArgumentException("invalid artwork origin");
		return normalized;
	}

	private static String normalizeWallet(String value) {
		if (value == null || !WALLET_ADDRESS.matcher(value).matches()) {
			throw new IllegalArgumentException("creatorAddress must be a 20-byte hexadecimal address");
		}
		return value.toLowerCase(Locale.ROOT);
	}

	private static String requireMetadataUri(String value) {
		if (value == null || value.isBlank()) throw new IllegalArgumentException("metadataUri must not be blank");
		URI uri = URI.create(value);
		if (!"s3".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getPath().length() <= 1) {
			throw new IllegalArgumentException("metadataUri must be an s3 URI with bucket and object key");
		}
		return value;
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of().formatHex(
					MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
