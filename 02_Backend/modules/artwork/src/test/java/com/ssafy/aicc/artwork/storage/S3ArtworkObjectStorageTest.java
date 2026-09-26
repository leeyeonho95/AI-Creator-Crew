package com.ssafy.aicc.artwork.storage;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** MinIO 읽기 오류 분류. 실제로 객체가 없을 때만 "객체 없음"이고, 나머지는 일시 장애(503)다 */
class S3ArtworkObjectStorageTest {

	private S3Client client;
	private S3ArtworkObjectStorage storage;

	@BeforeEach
	void setUp() {
		client = mock(S3Client.class);
		storage = new S3ArtworkObjectStorage(client, mock(S3Presigner.class), "bucket");
	}

	@Test
	void missingKeyInAnExistingBucketIsObjectNotFound() {
		when(client.headObject(any(HeadObjectRequest.class))).thenThrow(NoSuchKeyException.builder().statusCode(404).build());
		when(client.headBucket(any(HeadBucketRequest.class))).thenReturn(HeadBucketResponse.builder().build());

		assertCode(ArtworkErrorCode.UPLOAD_OBJECT_NOT_FOUND);
	}

	/** HEAD 의 404 는 본문이 없어 키 없음처럼 보여도 버킷이 없을 수 있다 — 설정·장애 문제라 영구 실패가 아니다 */
	@Test
	void notFoundWhileTheBucketIsAlsoUnreachableIsUnavailable() {
		when(client.headObject(any(HeadObjectRequest.class))).thenThrow(NoSuchKeyException.builder().statusCode(404).build());
		when(client.headBucket(any(HeadBucketRequest.class))).thenThrow(NoSuchBucketException.builder().statusCode(404).build());

		assertCode(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}

	@Test
	void anotherNotFoundCodeIsUnavailable() {
		when(client.headObject(any(HeadObjectRequest.class))).thenThrow(S3Exception.builder().statusCode(404)
				.awsErrorDetails(AwsErrorDetails.builder().errorCode("NoSuchBucket").build()).build());

		assertCode(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}

	@Test
	void connectionFailureTimeoutAndServerErrorsAreUnavailable() {
		when(client.headObject(any(HeadObjectRequest.class)))
				.thenThrow(SdkClientException.create("Connection refused"))
				.thenThrow(SdkClientException.create("Read timed out"))
				.thenThrow(S3Exception.builder().statusCode(503).build())
				.thenThrow(S3Exception.builder().statusCode(403).build());

		for (int i = 0; i < 4; i++) {
			assertCode(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}

	private void assertCode(Object code) {
		assertThatThrownBy(() -> storage.read("works/1/x.png", 1024))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(code);
	}
}
