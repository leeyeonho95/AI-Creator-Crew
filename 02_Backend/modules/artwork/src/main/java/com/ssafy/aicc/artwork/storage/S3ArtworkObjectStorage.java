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
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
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
				throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE);
			}
			return new StoredObject(bytes, head.contentType(), head.contentLength());
		} catch (S3Exception exception) {
			if (exception.statusCode() == 404) {
				throw new BusinessException(ArtworkErrorCode.UPLOAD_OBJECT_NOT_FOUND);
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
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
		} catch (S3Exception exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}
}
