package com.ssafy.aicc.identityservice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.application.ProfileImageUrlProvider;

import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * 프로필 사진의 화면용 주소. {@code users.profile_image} 의 객체 키를 서명한다.
 *
 * <p><b>{@code avatars/} 접두사만 서명한다.</b> 그 접두사가 Identity 소유다
 * ({@code features/identity/msa-identity-service.md} §4.3). 다른 키가 들어 있으면 서명하지 않고
 * 사진이 없는 것으로 답한다 — Identity 가 작품 원본 같은 남의 객체를 서명해 주는 창구가 되지 않게 한다.
 *
 * <p>{@code profile_image} 는 JPA 엔티티에 매핑돼 있지 않아 한 칸만 SQL 로 읽는다.
 */
@Component
class AvatarUrlProvider implements ProfileImageUrlProvider {

	static final String AVATAR_PREFIX = "avatars/";

	private static final Logger log = LoggerFactory.getLogger(AvatarUrlProvider.class);

	private final JdbcClient jdbcClient;
	private final S3Presigner presigner;
	private final AvatarStorageProperties properties;

	AvatarUrlProvider(JdbcClient jdbcClient, S3Presigner presigner, AvatarStorageProperties properties) {
		this.jdbcClient = jdbcClient;
		this.presigner = presigner;
		this.properties = properties;
	}

	@Override
	public String urlOf(long userId) {
		String objectKey = jdbcClient.sql("SELECT profile_image FROM users WHERE id = :userId")
				.param("userId", userId)
				.query(String.class)
				.optional()
				.orElse(null);
		if (objectKey == null || objectKey.isBlank()) {
			return null;
		}
		if (!objectKey.startsWith(AVATAR_PREFIX)) {
			log.warn("avatars/ 밖의 프로필 사진 키는 서명하지 않는다 userId={}", userId);
			return null;
		}
		GetObjectRequest getObject = GetObjectRequest.builder()
				.bucket(properties.bucket())
				.key(objectKey)
				.build();
		return presigner.presignGetObject(request -> request
						.signatureDuration(properties.getUrlTtl())
						.getObjectRequest(getObject))
				.url()
				.toExternalForm();
	}
}
