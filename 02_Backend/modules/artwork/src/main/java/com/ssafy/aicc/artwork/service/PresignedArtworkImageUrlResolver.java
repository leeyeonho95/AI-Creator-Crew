package com.ssafy.aicc.artwork.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;

import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;

@Component
public class PresignedArtworkImageUrlResolver implements ArtworkImageUrlResolver {

	private final S3Presigner presigner;
	private final String bucket;
	private final Duration ttl;

	public PresignedArtworkImageUrlResolver(
			S3Presigner presigner,
			@Value("${aicc.storage.bucket:aicc-artworks}") String bucket,
			@Value("${aicc.storage.get-url-ttl:10m}") Duration ttl
	) {
		this.presigner = presigner;
		this.bucket = bucket;
		this.ttl = ttl;
	}

	@Override
	public String resolve(String objectKey) {
		return resolve(objectKey, ttl);
	}

	@Override
	public String resolve(String objectKey, Duration signatureDuration) {
		var getObject = GetObjectRequest.builder().bucket(bucket).key(objectKey).build();
		return presigner
				.presignGetObject(request -> request.signatureDuration(signatureDuration).getObjectRequest(getObject))
				.url().toExternalForm();
	}

	@Override
	public String resolveDownload(String objectKey, String originalFilename, String contentType) {
		String filename = originalFilename == null || originalFilename.isBlank() ? "artwork" : originalFilename;
		String encodedFilename = UriUtils.encode(filename.replace("\r", "").replace("\n", ""), StandardCharsets.UTF_8);
		var getObject = GetObjectRequest.builder()
				.bucket(bucket)
				.key(objectKey)
				.responseContentDisposition("attachment; filename=\"artwork\"; filename*=UTF-8''" + encodedFilename);
		if (contentType != null && !contentType.isBlank()) {
			getObject.responseContentType(contentType);
		}
		return presigner.presignGetObject(request -> request
				.signatureDuration(ttl)
				.getObjectRequest(getObject.build()))
				.url().toExternalForm();
	}
}
