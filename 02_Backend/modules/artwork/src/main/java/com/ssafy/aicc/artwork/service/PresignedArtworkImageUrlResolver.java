package com.ssafy.aicc.artwork.service;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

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
		var getObject = GetObjectRequest.builder().bucket(bucket).key(objectKey).build();
		return presigner.presignGetObject(request -> request.signatureDuration(ttl).getObjectRequest(getObject))
				.url().toExternalForm();
	}
}
