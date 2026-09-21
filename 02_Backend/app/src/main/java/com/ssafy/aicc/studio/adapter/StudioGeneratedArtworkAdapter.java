package com.ssafy.aicc.studio.adapter;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Optional;
import java.util.UUID;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.ArtworkGenerationMetadata;
import com.ssafy.aicc.artwork.domain.PromptVisibility;
import com.ssafy.aicc.artwork.repository.ArtworkGenerationMetadataRepository;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.service.EthereumKeccak256;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage.StoredObject;
import com.ssafy.aicc.studio.application.GeneratedArtworkPort;
import com.ssafy.aicc.studio.application.GeneratedObjectMissingException;

/**
 * 워커가 MinIO에 올린 그림을 `artworks` 행으로 만든다.
 *
 * <p><b>객체를 한 번 내려받는다.</b> `ck_artworks_upload_state` 가 ACTIVE에
 * {@code image_sha256_hash} 를 요구하는데 워커 결과에는 해시가 없기 때문이다. 이 읽기가
 * 설계 문서 3절의 {@code headObject} 검증도 겸한다 — 못 읽으면 객체가 없는 것이다.
 *
 * <p>「이미지는 Spring을 통과하지 않는다」에 어긋나지 않는다. 그 규칙은 <b>브라우저로 내보내는
 * 경로</b>를 말하고, 기존 업로드 완료(`ArtworkUploadService.complete`)도 같은 방식으로 읽는다.
 *
 * <p>{@code ArtworkImageInspector} 를 쓰지 않는다. 그쪽은 {@code MINIMUM_SIDE = 1024} 를
 * 강제하는데 16:9 · resolution 1024 는 1344×768 이라 튕긴다. 사용자 업로드에 걸어 둔 품질
 * 하한을 우리가 만든 그림에 적용할 이유가 없다 — 치수는 우리 레지스트리가 정한 값이다.
 */
@Component
class StudioGeneratedArtworkAdapter implements GeneratedArtworkPort {

	private static final Logger log = LoggerFactory.getLogger(StudioGeneratedArtworkAdapter.class);

	/** 생성물은 1024² PNG가 1.3MB다. 업로드 상한과 같은 값을 쓴다. */
	private static final long MAXIMUM_BYTES = 10L * 1024 * 1024;

	private static final String DEFAULT_CONTENT_TYPE = "image/png";

	private final ArtworkObjectStorage objectStorage;
	private final ArtworkRepository artworkRepository;
	private final ArtworkGenerationMetadataRepository metadataRepository;
	private final AiAnalysisJobRepository analysisJobs;
	private final Clock clock;

	StudioGeneratedArtworkAdapter(
			ArtworkObjectStorage objectStorage,
			ArtworkRepository artworkRepository,
			ArtworkGenerationMetadataRepository metadataRepository,
			AiAnalysisJobRepository analysisJobs,
			Clock clock) {
		this.objectStorage = objectStorage;
		this.artworkRepository = artworkRepository;
		this.metadataRepository = metadataRepository;
		this.analysisJobs = analysisJobs;
		this.clock = clock;
	}

	@Override
	@Transactional
	public StoredArtwork store(StoreGeneratedArtwork command) {
		StoredObject stored = read(command.objectKey());
		byte[] bytes = stored.bytes();
		if (bytes.length == 0) {
			throw new GeneratedObjectMissingException(command.objectKey(), null);
		}
		String sha256 = sha256(bytes);

		Optional<Artwork> existing =
				artworkRepository.findByCreatorIdAndImageSha256Hash(command.creatorId(), sha256);
		if (existing.isPresent()) {
			// 같은 모델·프롬프트·seed 면 바이트가 같다. uk_artworks_creator_image_hash 가 막으므로
			// INSERT를 시도해 예외를 잡는 대신 먼저 조회한다 - 예외로 흐르면 트랜잭션이 더러워진다.
			queueAnalysisIfMissing(existing.get());
			return new StoredArtwork(existing.get().getId(), true);
		}

		Dimensions dimensions = dimensions(bytes, command);
		OffsetDateTime now = OffsetDateTime.now(clock);
		Artwork artwork = Artwork.createGeneratedPending(
				command.creatorId(), command.title(), null, command.objectKey(), null, now);
		artwork.completeUpload(
				contentType(stored), bytes.length, dimensions.width(), dimensions.height(), sha256,
				EthereumKeccak256.hash(bytes), now);
		// 출품 전까지 감춘다. ACTIVE + hidden=false 로 넣으면 GET /api/works/{id}/download 가
		// permitAll 이고 status·hidden 만 보므로, 소각도 유해 판정도 거치기 전에 순차 id 를
		// 찍어 본 제3자가 원본을 내려받는다. 설계 문서 3절이 이 INSERT 를 "미출품"으로 정했다.
		artwork.hide(now);
		artworkRepository.save(artwork);
		metadataRepository.save(ArtworkGenerationMetadata.create(
				artwork,
				command.prompt(),
				command.modelName(),
				command.seed(),
				PromptVisibility.PRIVATE,
				null));
		analysisJobs.save(AiAnalysisJob.queue(artwork.getId(), 1, UUID.randomUUID()));
		return new StoredArtwork(artwork.getId(), false);
	}

	private void queueAnalysisIfMissing(Artwork artwork) {
		if (artwork.getStatus() == ArtworkStatus.ANALYSIS_PENDING
				&& analysisJobs.findByArtworkIdAndRevision(artwork.getId(), 1).isEmpty()) {
			analysisJobs.save(AiAnalysisJob.queue(artwork.getId(), 1, UUID.randomUUID()));
		}
	}

	private StoredObject read(String objectKey) {
		try {
			return objectStorage.read(objectKey, MAXIMUM_BYTES);
		} catch (RuntimeException exception) {
			throw new GeneratedObjectMissingException(objectKey, exception);
		}
	}

	private static String contentType(StoredObject stored) {
		// ACTIVE 는 content type 이 NOT NULL 이어야 한다. MinIO가 비워 보내면 PNG로 본다.
		String contentType = stored.contentType();
		return contentType == null || contentType.isBlank() ? DEFAULT_CONTENT_TYPE : contentType;
	}

	/**
	 * 바이트에서 직접 읽는다. 워커가 준 값을 그대로 믿으면 0이나 null이 왔을 때
	 * {@code ck_artworks_image_dimensions_positive} 에 걸려 잡 전체가 실패한다.
	 *
	 * <p>헤더만 읽는다. {@code ImageIO.read} 는 픽셀을 전부 풀어 1024²에 4MB를 쓴다.
	 */
	private Dimensions dimensions(byte[] bytes, StoreGeneratedArtwork command) {
		try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
			Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
			if (readers.hasNext()) {
				ImageReader reader = readers.next();
				try {
					reader.setInput(input);
					return new Dimensions(reader.getWidth(0), reader.getHeight(0));
				} finally {
					reader.dispose();
				}
			}
		} catch (java.io.IOException exception) {
			log.warn("생성물 치수를 읽지 못했습니다 objectKey={}", command.objectKey(), exception);
		}
		if (command.width() > 0 && command.height() > 0) {
			return new Dimensions(command.width(), command.height());
		}
		throw new GeneratedObjectMissingException(command.objectKey(), null);
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}

	private record Dimensions(int width, int height) {
	}
}
