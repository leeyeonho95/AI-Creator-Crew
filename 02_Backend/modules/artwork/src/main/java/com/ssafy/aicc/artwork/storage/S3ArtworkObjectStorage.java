package com.ssafy.aicc.artwork.storage;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Component
public class S3ArtworkObjectStorage implements ArtworkObjectStorage {

	private final S3Client client;
	private final S3Presigner presigner;
	private final String bucket;

	public S3ArtworkObjectStorage(
			S3Client client,
			S3Presigner presigner,
			@Value("${aicc.storage.bucket:aicc-artworks}") String bucket
	) {
		this.client = client;
		this.presigner = presigner;
		this.bucket = bucket;
	}

	@Override
	public UploadTarget preparePut(String objectKey, String contentType, Duration ttl) {
		PutObjectRequest putObject = PutObjectRequest.builder()
				.bucket(bucket)
				.key(objectKey)
				.contentType(contentType)
				.build();
		var request = presigner.presignPutObject(builder -> builder
				.signatureDuration(ttl)
				.putObjectRequest(putObject));
		return new UploadTarget(
				request.url().toExternalForm(),
				OffsetDateTime.now(ZoneOffset.UTC).plus(ttl),
				Map.of("Content-Type", contentType)
		);
	}

	/**
	 * 객체를 읽는다. <b>실제로 객체가 없을 때만</b> {@code UPLOAD_OBJECT_NOT_FOUND} 다 — 오류 코드가 {@code NoSuchKey} 이고 버킷은
	 * 있는 경우다. HEAD 의 404 는 본문이 없어 버킷이 없는 것과 구별되지 않으므로 버킷을 한 번 더 확인한다. 연결 실패·시간 초과·
	 * 5xx·버킷 없음·권한 오류는 기다리거나 설정을 고치면 풀리므로 {@code EXTERNAL_SERVICE_UNAVAILABLE}(503)이다.
	 */
	@Override
	public StoredObject read(String objectKey, long maximumBytes) {
		try {
			var head = client.headObject(HeadObjectRequest.builder().bucket(bucket).key(objectKey).build());
			if (head.contentLength() == null || head.contentLength() <= 0 || head.contentLength() > maximumBytes) {
				throw new BusinessException(ArtworkErrorCode.FILE_TOO_LARGE);
			}
			ResponseBytes<GetObjectResponse> response = client.getObjectAsBytes(
					GetObjectRequest.builder().bucket(bucket).key(objectKey).build());
			byte[] bytes = response.asByteArray();
			if (bytes.length != head.contentLength()) {
				// 읽는 사이에 끊겼거나 객체가 바뀌었다. 다시 읽으면 풀릴 수 있다
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
			}
			return new StoredObject(bytes, head.contentType(), head.contentLength());
		} catch (NoSuchKeyException missing) {
			throw objectMissingIfBucketExists();
		} catch (S3Exception exception) {
			if (exception.statusCode() == 404 && isNoSuchKey(exception)) {
				throw objectMissingIfBucketExists();
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		} catch (SdkClientException unreachable) {
			// 연결 거부·시간 초과·응답 끊김. 객체가 없다는 뜻이 아니다
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}

	private static boolean isNoSuchKey(S3Exception exception) {
		return exception.awsErrorDetails() != null && "NoSuchKey".equals(exception.awsErrorDetails().errorCode());
	}

	private BusinessException objectMissingIfBucketExists() {
		try {
			client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
			return new BusinessException(ArtworkErrorCode.UPLOAD_OBJECT_NOT_FOUND);
		} catch (SdkException bucketUnavailable) {
			return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}

	@Override
	public String write(String objectKey, byte[] bytes, String contentType) {
		try {
			client.putObject(PutObjectRequest.builder()
					.bucket(bucket)
					.key(objectKey)
					.contentType(contentType)
					.build(), RequestBody.fromBytes(bytes));
			return "s3://" + bucket + "/" + objectKey;
		} catch (S3Exception | SdkClientException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}
}
