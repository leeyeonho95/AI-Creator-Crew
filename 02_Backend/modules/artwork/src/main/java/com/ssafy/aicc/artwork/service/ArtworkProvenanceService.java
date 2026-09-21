package com.ssafy.aicc.artwork.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.ssafy.aicc.artwork.service.ArtworkProvenanceTransaction.ProvenanceSource;
import com.ssafy.aicc.artwork.storage.ArtworkImageInspector;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;

@Service
public class ArtworkProvenanceService {

	private static final String SCHEMA_VERSION = "work-metadata-v1";
	private static final String JSON_CONTENT_TYPE = "application/json";
	private static final ObjectMapper CANONICAL_JSON = JsonMapper.builder().build();

	private final ArtworkProvenanceTransaction transaction;
	private final ArtworkObjectStorage objectStorage;

	public ArtworkProvenanceService(
			ArtworkProvenanceTransaction transaction,
			ArtworkObjectStorage objectStorage
	) {
		this.transaction = transaction;
		this.objectStorage = objectStorage;
	}

	public PreparedArtworkProvenance prepare(long artworkId) {
		ProvenanceSource source = transaction.load(artworkId);
		String contentHash = source.imageKeccak256Hash();
		if (contentHash == null) {
			byte[] image = objectStorage.read(
					source.imageObjectKey(), ArtworkImageInspector.MAXIMUM_BYTES).bytes();
			contentHash = EthereumKeccak256.hash(image);
			transaction.recordImageHash(source.artworkId(), source.imageObjectKey(), contentHash);
		}

		byte[] canonicalMetadata = canonicalMetadata(source);
		String metadataHash = EthereumKeccak256.hash(canonicalMetadata);
		String objectKey = "work-metadata/" + source.artworkId() + "/" + metadataHash + ".json";
		String metadataUri = objectStorage.write(objectKey, canonicalMetadata, JSON_CONTENT_TYPE);
		return new PreparedArtworkProvenance(
				source.artworkId(), source.creatorId(), source.origin(),
				contentHash, metadataHash, metadataUri);
	}

	private byte[] canonicalMetadata(ProvenanceSource source) {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("schemaVersion", SCHEMA_VERSION);
		values.put("artworkId", Long.toString(source.artworkId()));
		values.put("prompt", source.prompt());
		values.put("modelName", source.modelName());
		values.put("seed", source.seed());
		try {
			return CANONICAL_JSON.writeValueAsBytes(values);
		} catch (JacksonException exception) {
			throw new IllegalStateException("canonical artwork metadata serialization failed", exception);
		}
	}
}
