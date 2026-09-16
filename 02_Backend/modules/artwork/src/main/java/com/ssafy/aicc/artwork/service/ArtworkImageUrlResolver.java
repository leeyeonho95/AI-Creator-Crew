package com.ssafy.aicc.artwork.service;

public interface ArtworkImageUrlResolver {

	String resolve(String objectKey);

	String resolveDownload(String objectKey, String originalFilename, String contentType);
}
