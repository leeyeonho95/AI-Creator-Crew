package com.ssafy.aicc.common.security;

import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.KeyUse;

/**
 * Access Token 서명 키(ES256, P-256)를 PEM 에서 읽는다.
 *
 * <p>키는 {@code openssl} 로 만든다. 개인키는 PKCS#8(BEGIN PRIVATE KEY), 공개키는 X.509
 * (BEGIN PUBLIC KEY)다. 환경 변수에 넣기 쉽게 머리·꼬리 줄과 공백을 지우고 읽으므로
 * 본문 base64 한 줄만 넣어도 된다({@code features/identity/msa-identity-service.md} §5.3).
 */
public final class EcPemKeys {

	private EcPemKeys() {
	}

	/** 검증만 하는 쪽이 쓴다 */
	public static ECKey publicKey(String publicPem, String keyId) {
		requireText(keyId, "key id");
		return builder(parsePublic(publicPem)).keyID(keyId).build();
	}

	/**
	 * 발급하는 쪽이 쓴다. 두 키가 한 쌍인지 실제로 서명·검증해 보고, 아니면 여기서 멈춘다 —
	 * 짝이 안 맞는 키로 기동하면 아무도 검증 못 하는 토큰을 계속 발급하게 된다.
	 */
	public static ECKey keyPair(String privatePem, String publicPem, String keyId) {
		requireText(keyId, "key id");
		ECPrivateKey privateKey = parsePrivate(privatePem);
		ECKey key = builder(parsePublic(publicPem)).privateKey(privateKey).keyID(keyId).build();
		requireMatchingPair(key);
		return key;
	}

	private static ECKey.Builder builder(ECPublicKey publicKey) {
		if (!Curve.P_256.equals(Curve.forECParameterSpec(publicKey.getParams()))) {
			throw new IllegalArgumentException("Access token keys must use the P-256 curve");
		}
		return new ECKey.Builder(Curve.P_256, publicKey)
				.keyUse(KeyUse.SIGNATURE)
				.algorithm(JWSAlgorithm.ES256);
	}

	private static ECPublicKey parsePublic(String pem) {
		try {
			return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der(pem)));
		} catch (Exception exception) {
			throw new IllegalArgumentException("Invalid EC public key (expected X.509 PEM)", exception);
		}
	}

	private static ECPrivateKey parsePrivate(String pem) {
		try {
			return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der(pem)));
		} catch (Exception exception) {
			throw new IllegalArgumentException("Invalid EC private key (expected PKCS#8 PEM)", exception);
		}
	}

	private static byte[] der(String pem) {
		if (pem == null || pem.isBlank()) {
			throw new IllegalArgumentException("PEM is required");
		}
		String body = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\\\n", "").replaceAll("\\s", "");
		return Base64.getDecoder().decode(body);
	}

	private static void requireMatchingPair(ECKey key) {
		try {
			JWSObject probe = new JWSObject(new JWSHeader(JWSAlgorithm.ES256), new Payload("key-pair-check"));
			probe.sign(new ECDSASigner(key));
			if (!probe.verify(new ECDSAVerifier(key.toPublicJWK()))) {
				throw new IllegalArgumentException("Access token private and public keys do not match");
			}
		} catch (JOSEException exception) {
			throw new IllegalArgumentException("Access token key pair check failed", exception);
		}
	}

	private static void requireText(String value, String name) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("Access token " + name + " is required");
		}
	}
}
