package com.ssafy.aicc.artwork.generated;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkGenerationMetadata;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.PromptVisibility;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.ArtworkGenerationMetadataRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.service.EthereumKeccak256;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage.StoredObject;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * Studio 워커가 MinIO에 올린 그림을 `artworks` 행으로 만든다 — Artwork 소유 쓰기(MSA 3a, 상위 설계 §4.2
 * "Studio 생성물을 작품으로 등록하는 내부 command"). 전환기에는 app 의 Studio 어댑터가 같은 프로세스에서
 * 부르고, 5단계부터는 {@code POST /internal/v1/artworks/generated} 로 부른다.
 *
 * <p><b>멱등이다.</b> 멱등 키는 객체 키다 — Studio 잡마다 고정되고 {@code uk_artworks_image_object_key} 가 지킨다(MSA
 * 5단계). 같은 키로 다시 부르면(등록 재시도) 객체를 다시 내려받지 않고 처음 만든 작품 번호를 처음과 같은 답으로 준다.
 * 키가 달라도 같은 창작자가 같은 바이트를 보내면(같은 모델·프롬프트·seed) 새 행을 만들지 않고 있던 작품 번호를
 * {@code reused=true} 로 준다({@code uk_artworks_creator_image_hash}).
 *
 * <p><b>객체를 한 번 내려받는다.</b> `ck_artworks_upload_state` 가 ACTIVE에
 * {@code image_sha256_hash} 를 요구하는데 워커 결과에는 해시가 없기 때문이다. 이 읽기가
 * 설계 문서 3절의 {@code headObject} 검증도 겸한다 — 객체가 실제로 없을 때만 영구 실패이고, MinIO 일시 장애는 다시 시도한다.
 *
 * <p>「이미지는 Spring을 통과하지 않는다」에 어긋나지 않는다. 그 규칙은 <b>브라우저로 내보내는
 * 경로</b>를 말하고, 기존 업로드 완료(`ArtworkUploadService.complete`)도 같은 방식으로 읽는다.
 *
 * <p>{@code ArtworkImageInspector} 를 쓰지 않는다. 그쪽은 {@code MINIMUM_SIDE = 1024} 를
 * 강제하는데 16:9 · resolution 1024 는 1344×768 이라 튕긴다. 사용자 업로드에 걸어 둔 품질
 * 하한을 우리가 만든 그림에 적용할 이유가 없다 — 치수는 우리 레지스트리가 정한 값이다.
 */
@Service
public class GeneratedArtworkRegistration {

	private static final Logger log = LoggerFactory.getLogger(GeneratedArtworkRegistration.class);

	/** 생성물은 1024² PNG가 1.3MB다. 업로드 상한과 같은 값을 쓴다. */
	private static final long MAXIMUM_BYTES = 10L * 1024 * 1024;

	private static final String DEFAULT_CONTENT_TYPE = "image/png";

	private final ArtworkObjectStorage objectStorage;
	private final ArtworkRepository artworkRepository;
	private final ArtworkGenerationMetadataRepository metadataRepository;
	private final AiAnalysisJobRepository analysisJobs;
	private final Clock clock;

	private final TransactionTemplate transaction;

	GeneratedArtworkRegistration(
			ArtworkObjectStorage objectStorage,
			ArtworkRepository artworkRepository,
			ArtworkGenerationMetadataRepository metadataRepository,
			AiAnalysisJobRepository analysisJobs,
			PlatformTransactionManager transactionManager,
			Clock clock) {
		this.objectStorage = objectStorage;
		this.artworkRepository = artworkRepository;
		this.metadataRepository = metadataRepository;
		this.analysisJobs = analysisJobs;
		this.transaction = new TransactionTemplate(transactionManager);
		this.clock = clock;
	}

	/**
	 * <b>MinIO 읽기는 DB 트랜잭션 밖이다.</b> 느린 MinIO 를 기다리는 동안 DB 연결을 붙잡지 않는다. 순서:
	 * <ol>
	 * <li>같은 키로 이미 만든 작품이 있으면 객체를 읽지 않고 그 번호를 준다(트랜잭션 없이 한 번 조회)
	 * <li>객체를 읽고 해시·치수를 구한다(트랜잭션 없음)
	 * <li>짧은 트랜잭션 안에서 키·바이트로 다시 확인하고 없으면 넣는다
	 * <li>그 사이 다른 요청이 같은 키·같은 바이트로 먼저 넣었으면(unique 제약) 그 행을 찾아 준다
	 * </ol>
	 *
	 * @throws GeneratedImageUnavailableException 객체가 실제로 없거나 쓸 수 없는 그림이다 — 다시 불러도 같다
	 * @throws BusinessException                  {@code EXTERNAL_SERVICE_UNAVAILABLE}: MinIO 일시 장애. 다시 부르면 된다
	 */
	public Registered register(Command command) {
		Optional<Registered> already = byObjectKey(command);
		if (already.isPresent()) {
			return already.get();
		}
		StoredObject stored = read(command.objectKey());
		byte[] bytes = stored.bytes();
		if (bytes.length == 0) {
			throw new GeneratedImageUnavailableException(command.objectKey(), null);
		}
		String sha256 = sha256(bytes);
		Dimensions dimensions = dimensions(bytes, command);
		try {
			return transaction.execute(status -> insert(command, stored, bytes, sha256, dimensions));
		} catch (DataIntegrityViolationException raced) {
			// 같은 키(uk_artworks_image_object_key)나 같은 바이트(uk_artworks_creator_image_hash)를 다른 요청이 먼저 넣었다
			return byObjectKey(command)
					.or(() -> artworkRepository.findByCreatorIdAndImageSha256Hash(command.creatorId(), sha256)
							.map(existing -> new Registered(existing.getId(), true)))
					.orElseThrow(() -> raced);
		}
	}

	private Optional<Registered> byObjectKey(Command command) {
		Optional<Artwork> registered = artworkRepository.findByImageObjectKey(command.objectKey());
		if (registered.isEmpty()) {
			return Optional.empty();
		}
		if (!registered.get().getCreatorId().equals(command.creatorId())) {
			// 남의 작품 키다. 잡의 키는 서버가 정하므로 정상 흐름에서는 생기지 않는다
			throw new GeneratedImageUnavailableException(command.objectKey(), null);
		}
		return Optional.of(new Registered(registered.get().getId(), false));
	}

	private Registered insert(Command command, StoredObject stored, byte[] bytes, String sha256, Dimensions dimensions) {
		Optional<Registered> already = byObjectKey(command);
		if (already.isPresent()) {
			return already.get();
		}
		Optional<Artwork> existing =
				artworkRepository.findByCreatorIdAndImageSha256Hash(command.creatorId(), sha256);
		if (existing.isPresent()) {
			// 같은 모델·프롬프트·seed 면 바이트가 같다. uk_artworks_creator_image_hash 가 막으므로
			// INSERT를 시도해 예외를 잡는 대신 먼저 조회한다 - 예외로 흐르면 트랜잭션이 더러워진다.
			queueAnalysisIfMissing(existing.get());
			return new Registered(existing.get().getId(), true);
		}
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
		artworkRepository.saveAndFlush(artwork);
		metadataRepository.save(ArtworkGenerationMetadata.create(
				artwork,
				command.prompt(),
				command.modelName(),
				command.seed(),
				PromptVisibility.PRIVATE,
				null));
		analysisJobs.save(AiAnalysisJob.queue(artwork.getId(), 1, UUID.randomUUID()));
		return new Registered(artwork.getId(), false);
	}

	private void queueAnalysisIfMissing(Artwork artwork) {
		if (artwork.getStatus() == ArtworkStatus.ANALYSIS_PENDING
				&& analysisJobs.findByArtworkIdAndRevision(artwork.getId(), 1).isEmpty()) {
			analysisJobs.save(AiAnalysisJob.queue(artwork.getId(), 1, UUID.randomUUID()));
		}
	}

	/**
	 * 객체가 <b>실제로 없거나</b>(버킷은 있고 키가 없다) 한도를 넘는 크기면 다시 불러도 같으므로
	 * {@link GeneratedImageUnavailableException}(부른 쪽이 잡을 {@code STORAGE_MISSING} 으로 닫는다). MinIO 연결 실패·시간 초과·
	 * 5xx 는 {@code EXTERNAL_SERVICE_UNAVAILABLE} 그대로 올려 부른 쪽이 다시 시도하게 한다.
	 */
	private StoredObject read(String objectKey) {
		try {
			return objectStorage.read(objectKey, MAXIMUM_BYTES);
		} catch (BusinessException exception) {
			if (exception.errorCode() == ArtworkErrorCode.UPLOAD_OBJECT_NOT_FOUND
					|| exception.errorCode() == ArtworkErrorCode.FILE_TOO_LARGE) {
				throw new GeneratedImageUnavailableException(objectKey, exception);
			}
			throw exception;
		} catch (RuntimeException unexpected) {
			// 분류하지 못한 저장소 오류는 일시 장애로 본다 — 영구 실패로 닫으면 되돌릴 길이 없다
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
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
	private Dimensions dimensions(byte[] bytes, Command command) {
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
		throw new GeneratedImageUnavailableException(command.objectKey(), null);
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}

	/** 워커가 준 치수는 바이트에서 못 읽을 때만 쓴다 */
	public record Command(
			long creatorId,
			String objectKey,
			String title,
			String prompt,
			String modelName,
			String seed,
			int width,
			int height
	) {
	}

	/** @param reused 같은 바이트로 이미 만든 작품을 돌려줬으면 true */
	public record Registered(long artworkId, boolean reused) {
	}

	private record Dimensions(int width, int height) {
	}
}
