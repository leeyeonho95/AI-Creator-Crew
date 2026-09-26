package com.ssafy.aicc.studioservice;

import java.net.URI;
import java.time.Duration;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import com.ssafy.aicc.studio.application.GeneratedImageUrlPort;

/**
 * 생성 결과의 열람 주소를 서명한다(MSA 5단계). 서명은 로컬 계산이라 Artwork 를 부르지 않는다. 설정 이름과 방식은 app 의
 * {@code StudioPresignedImageUrlAdapter}(Artwork 해석기에 위임)와 같다 — 같은 버킷·키·공개 주소.
 *
 * <p>수명은 갤러리(10분)와 따로 {@code aicc.storage.studio-presign-ttl}(기본 60분)이다. 화면이 결과를 상태로 들고 있고
 * 갱신 경로가 없다.
 */
@Component
class PresignedGeneratedImageUrl implements GeneratedImageUrlPort, DisposableBean {

	private final S3Presigner presigner;
	private final String bucket;
	private final Duration ttl;

	PresignedGeneratedImageUrl(
			@Value("${aicc.storage.public-endpoint}") String publicEndpoint,
			@Value("${aicc.storage.access-key}") String accessKey,
			@Value("${aicc.storage.secret-key}") String secretKey,
			@Value("${aicc.storage.bucket}") String bucket,
			@Value("${aicc.storage.studio-presign-ttl:60m}") Duration ttl
	) {
		this.presigner = S3Presigner.builder()
				.endpointOverride(URI.create(publicEndpoint))
				.region(Region.US_EAST_1)
				.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
				.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
				.build();
		this.bucket = bucket;
		this.ttl = ttl;
	}

	@Override
	public String mediumUrl(String objectKey) {
		var getObject = GetObjectRequest.builder().bucket(bucket).key(objectKey).build();
		return presigner.presignGetObject(request -> request.signatureDuration(ttl).getObjectRequest(getObject))
				.url().toExternalForm();
	}

	@Override
	public void destroy() {
		presigner.close();
	}
}
