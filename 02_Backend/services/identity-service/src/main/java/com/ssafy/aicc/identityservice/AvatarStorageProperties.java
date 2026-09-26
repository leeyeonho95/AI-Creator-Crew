package com.ssafy.aicc.identityservice;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 프로필 사진 서명에 쓰는 객체 저장소 설정. 키 이름은 app 의 {@code aicc.storage.*} 와 같다.
 *
 * @param publicEndpoint 브라우저가 여는 주소. 서명 URL 에 그대로 박혀 나간다
 * @param getUrlTtl      서명 URL 유효 시간. app 의 작품 이미지와 같은 기본값이다
 */
@ConfigurationProperties("aicc.storage")
record AvatarStorageProperties(
		String publicEndpoint,
		String accessKey,
		String secretKey,
		String bucket,
		Duration getUrlTtl
) {

	AvatarStorageProperties {
		requireText(publicEndpoint, "MINIO_PUBLIC_ENDPOINT");
		requireText(accessKey, "MINIO_ACCESS_KEY");
		requireText(secretKey, "MINIO_SECRET_KEY");
		requireText(bucket, "MINIO_BUCKET");
		if (getUrlTtl == null || getUrlTtl.isZero() || getUrlTtl.isNegative()) {
			throw new IllegalArgumentException("aicc.storage.get-url-ttl must be positive");
		}
	}

	private static void requireText(String value, String name) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(name + " is required");
		}
	}
}
