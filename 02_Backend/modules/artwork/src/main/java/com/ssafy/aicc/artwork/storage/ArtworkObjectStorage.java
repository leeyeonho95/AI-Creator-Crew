package com.ssafy.aicc.artwork.storage;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;

public interface ArtworkObjectStorage {

	UploadTarget preparePut(String objectKey, String contentType, Duration ttl);

	StoredObject read(String objectKey, long maximumBytes);

	String write(String objectKey, byte[] bytes, String contentType);

	record UploadTarget(String url, OffsetDateTime expiresAt, Map<String, String> requiredHeaders) {
	}

	record StoredObject(byte[] bytes, String contentType, long sizeBytes) {
		public StoredObject {
			bytes = bytes.clone();
		}

		@Override
		public byte[] bytes() {
			return bytes.clone();
		}
	}
}
