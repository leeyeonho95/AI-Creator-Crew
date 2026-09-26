package com.ssafy.aicc.identityservice;

import java.net.URI;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * 프로필 사진 서명기. app 의 {@code ArtworkStorageConfiguration} 과 같은 방식으로 만든다
 * (MinIO, path-style, us-east-1) — 같은 객체에 같은 모양의 주소가 나와야 한다.
 *
 * <p>서명은 네트워크 호출이 아니라 로컬 계산이라 S3 클라이언트는 두지 않는다. 사진 올리기·지우기는
 * 전환기 동안 app 에 남는다({@code features/identity/msa-identity-service.md} §3.2).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AvatarStorageProperties.class)
class AvatarStorageConfiguration {

	@Bean(destroyMethod = "close")
	S3Presigner avatarS3Presigner(AvatarStorageProperties properties) {
		return S3Presigner.builder()
				.endpointOverride(URI.create(properties.publicEndpoint()))
				.region(Region.US_EAST_1)
				.credentialsProvider(StaticCredentialsProvider.create(
						AwsBasicCredentials.create(properties.accessKey(), properties.secretKey())))
				.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
				.build();
	}
}
