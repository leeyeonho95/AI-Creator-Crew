package com.ssafy.aicc.artwork.service;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkGenerationMetadata;
import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.PromptVisibility;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.domain.TagSource;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.repository.ArtworkGenerationMetadataRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;
import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.artwork.storage.ArtworkImageDerivativeFactory;
import com.ssafy.aicc.artwork.storage.ArtworkImageInspector;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;
import com.ssafy.aicc.artwork.web.dto.PrepareWorkUploadRequest;
import com.ssafy.aicc.artwork.web.dto.PrepareWorkUploadResponse;
import com.ssafy.aicc.artwork.web.dto.CompleteWorkUploadResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
public class ArtworkUploadService {

	private static final Duration UPLOAD_TTL = Duration.ofMinutes(15);

	private static final Logger log = LoggerFactory.getLogger(ArtworkUploadService.class);

	private final ArtworkRepository artworkRepository;
	private final ArtworkGenerationMetadataRepository metadataRepository;
	private final ArtworkTagRepository artworkTagRepository;
	private final TagRepository tagRepository;
	private final ArtworkObjectStorage objectStorage;
	private final ArtworkImageInspector imageInspector;
	private final ArtworkImageUrlResolver imageUrlResolver;
	private final ArtworkUploadCompletionTransaction completionTransaction;
	private final ArtworkImageDerivativeFactory derivativeFactory;

	public ArtworkUploadService(
			ArtworkRepository artworkRepository,
			ArtworkGenerationMetadataRepository metadataRepository,
			ArtworkTagRepository artworkTagRepository,
			TagRepository tagRepository,
			ArtworkObjectStorage objectStorage,
			ArtworkImageInspector imageInspector,
			ArtworkImageUrlResolver imageUrlResolver,
			ArtworkUploadCompletionTransaction completionTransaction,
			ArtworkImageDerivativeFactory derivativeFactory
	) {
		this.artworkRepository = artworkRepository;
		this.metadataRepository = metadataRepository;
		this.artworkTagRepository = artworkTagRepository;
		this.tagRepository = tagRepository;
		this.objectStorage = objectStorage;
		this.imageInspector = imageInspector;
		this.imageUrlResolver = imageUrlResolver;
		this.completionTransaction = completionTransaction;
		this.derivativeFactory = derivativeFactory;
	}

	@Transactional
	public PrepareWorkUploadResponse prepare(long creatorId, PrepareWorkUploadRequest request) {
		validateFile(request.file());
		BigInteger promptPrice = promptPrice(request.promptVisibility(), request.promptPriceRaw());
		Tag primaryStyle = activeStyle(request.primaryStyleId());
		List<Tag> secondaryStyles = secondaryStyles(request.subStyleIds(), primaryStyle.getId());
		List<Tag> hashtags = hashtags(request.hashtags());

		String objectKey = objectKey(creatorId, request.file().contentType());
		OffsetDateTime expiresAt = OffsetDateTime.now(Clock.systemUTC()).plus(UPLOAD_TTL);
		Artwork artwork = Artwork.createPending(
				creatorId,
				request.title().trim(),
				trimToNull(request.description()),
				objectKey,
				request.file().filename().trim(),
				normalizedContentType(request.file().contentType()),
				request.file().sizeBytes(),
				expiresAt
		);
		artwork.declareStyle(primaryStyle.getId());
		artworkRepository.save(artwork);
		metadataRepository.save(ArtworkGenerationMetadata.create(
				artwork,
				request.prompt().trim(),
				request.model().trim(),
				trimToNull(request.seed()),
				request.promptVisibility(),
				promptPrice
		));
		artworkTagRepository.save(ArtworkTag.assign(artwork, primaryStyle, true, TagSource.USER, null));
		secondaryStyles.forEach(style -> artworkTagRepository.save(
				ArtworkTag.assign(artwork, style, false, TagSource.USER, null)));
		hashtags.forEach(tag -> artworkTagRepository.save(
				ArtworkTag.assign(artwork, tag, false, TagSource.USER, null)));

		var upload = objectStorage.preparePut(objectKey, normalizedContentType(request.file().contentType()), UPLOAD_TTL);
		return new PrepareWorkUploadResponse(
				String.valueOf(artwork.getId()),
				artwork.getStatus().name(),
				new PrepareWorkUploadResponse.UploadResponse(
						"PUT", upload.url(), upload.expiresAt(), upload.requiredHeaders())
		);
	}

	@Transactional
	public PrepareWorkUploadResponse refreshUploadUrl(long creatorId, long artworkId) {
		Artwork artwork = ownedArtwork(creatorId, artworkId);
		if (artwork.getStatus() == ArtworkStatus.ACTIVE) {
			throw new BusinessException(ArtworkErrorCode.UPLOAD_ALREADY_COMPLETED);
		}
		if (artwork.getStatus() != ArtworkStatus.UPLOAD_PENDING) {
			throw new BusinessException(ArtworkErrorCode.UPLOAD_NOT_REFRESHABLE);
		}

		var upload = objectStorage.preparePut(
				artwork.getImageObjectKey(), artwork.getImageContentType(), UPLOAD_TTL);
		artwork.refreshUploadExpiration(upload.expiresAt());
		saveAfterUploadStateChange(artwork);
		return new PrepareWorkUploadResponse(
				String.valueOf(artwork.getId()),
				artwork.getStatus().name(),
				new PrepareWorkUploadResponse.UploadResponse(
						"PUT", upload.url(), upload.expiresAt(), upload.requiredHeaders())
		);
	}

	public CompleteWorkUploadResponse complete(long creatorId, long artworkId) {
		Artwork artwork = ownedArtwork(creatorId, artworkId);
		if (isUploadCompleted(artwork.getStatus())) {
			return completedResponse(artwork);
		}
		if (artwork.getStatus() != ArtworkStatus.UPLOAD_PENDING) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "완료할 수 없는 작품 상태입니다.");
		}
		var stored = objectStorage.read(artwork.getImageObjectKey(), ArtworkImageInspector.MAXIMUM_BYTES);
		if (!artwork.getImageSizeBytes().equals(stored.sizeBytes())
				|| !artwork.getImageContentType().equals(normalizedContentType(stored.contentType()))) {
			throw new BusinessException(ArtworkErrorCode.UPLOAD_DECLARATION_MISMATCH);
		}
		var image = imageInspector.inspect(stored.bytes(), stored.contentType());
		ArtworkImageKeys derivatives = storeDerivatives(artworkId, artwork.getImageObjectKey(), stored.bytes());
		Artwork completed = completionTransaction.complete(creatorId, artworkId, image, derivatives);
		return completedResponse(completed);
	}

	private boolean isUploadCompleted(ArtworkStatus status) {
		return status == ArtworkStatus.ANALYSIS_PENDING
				|| status == ArtworkStatus.ACTIVE
				|| status == ArtworkStatus.REVIEW_NEEDED
				|| status == ArtworkStatus.REJECTED;
	}

	private void saveAfterUploadStateChange(Artwork artwork) {
		try {
			artworkRepository.saveAndFlush(artwork);
		} catch (ObjectOptimisticLockingFailureException exception) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "업로드 상태가 변경되었습니다. 다시 조회해 주세요.");
		}
	}

	private Artwork ownedArtwork(long creatorId, long artworkId) {
		return artworkRepository.findById(artworkId)
				.filter(candidate -> candidate.getCreatorId().equals(creatorId))
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
	}

	private CompleteWorkUploadResponse completedResponse(Artwork artwork) {
		// 업로드 직후 확인 화면이 한 장을 크게 본다. 원본이 아니라 중간본이다.
		// V20 이전 작품이나 파생 생성이 실패한 경우에는 원본으로 떨어진다.
		String mediumKey = artwork.getImageMediumObjectKey() == null
				? artwork.getImageObjectKey()
				: artwork.getImageMediumObjectKey();
		return new CompleteWorkUploadResponse(
				String.valueOf(artwork.getId()),
				artwork.getStatus().name(),
				imageUrlResolver.resolve(mediumKey),
				artwork.getImageWidth(),
				artwork.getImageHeight()
		);
	}

	private void validateFile(PrepareWorkUploadRequest.FileDeclaration file) {
		if (file.sizeBytes() > ArtworkImageInspector.MAXIMUM_BYTES) {
			throw new BusinessException(ArtworkErrorCode.FILE_TOO_LARGE);
		}
		if (!ArtworkImageInspector.SUPPORTED_CONTENT_TYPES.contains(normalizedContentType(file.contentType()))) {
			throw new BusinessException(ArtworkErrorCode.UNSUPPORTED_IMAGE_TYPE);
		}
	}

	private Tag activeStyle(long styleId) {
		Tag tag = tagRepository.findById(styleId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_REQUEST, "존재하지 않는 Style입니다."));
		if (tag.getCategory() != TagCategory.STYLE || !tag.isActive()) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "사용할 수 없는 Style입니다.");
		}
		return tag;
	}

	private List<Tag> secondaryStyles(List<Long> styleIds, long primaryStyleId) {
		LinkedHashSet<Long> unique = new LinkedHashSet<>(styleIds);
		if (unique.size() != styleIds.size() || unique.contains(primaryStyleId)) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "대표 Style과 보조 Style은 중복될 수 없습니다.");
		}
		return unique.stream().map(this::activeStyle).toList();
	}

	/* Hashtag 정규화와 가격 규칙은 {@link ArtworkMetadataPolicy} 로 옮겼다. 작품 수정
	   (`PATCH /api/users/me/works/{workId}`)이 같은 규칙을 써야 해서다 — 두 벌로 두면
	   정규화가 갈려서 같은 태그가 두 행이 되고 검색이 한쪽만 찾는다 */

	private List<Tag> hashtags(List<String> values) {
		return ArtworkMetadataPolicy.resolveHashtags(tagRepository, values);
	}

	private BigInteger promptPrice(PromptVisibility visibility, String rawPrice) {
		return ArtworkMetadataPolicy.promptPrice(visibility, rawPrice);
	}

	/**
	 * 화면용 파생본을 만들어 저장소에 올린다.
	 *
	 * <p><b>DB 트랜잭션 밖이다.</b> 리사이즈와 두 번의 업로드는 수백 ms 가 걸린다. 트랜잭션 안에서
	 * 하면 그동안 작품 행 잠금을 쥐고 있게 된다.
	 *
	 * <p><b>실패해도 업로드를 막지 않는다.</b> 그림은 이미 저장소에 있고, 썸네일이 없다고 등록을
	 * 거부하면 사용자가 잃는 것이 더 크다. 비어 있으면 읽는 쪽이 원본으로 떨어진다.
	 */
	private ArtworkImageKeys storeDerivatives(long artworkId, String originalKey, byte[] original) {
		var created = derivativeFactory.create(original, artworkId);
		if (created.isEmpty()) return ArtworkImageKeys.none();
		String thumbKey = derivativeKey(originalKey, "thumb");
		String mediumKey = derivativeKey(originalKey, "medium");
		try {
			objectStorage.write(thumbKey, created.get().thumb(), ArtworkImageDerivativeFactory.CONTENT_TYPE);
			objectStorage.write(mediumKey, created.get().medium(), ArtworkImageDerivativeFactory.CONTENT_TYPE);
		} catch (RuntimeException exception) {
			log.warn("Could not store artwork image derivatives. artworkId={}", artworkId, exception);
			return ArtworkImageKeys.none();
		}
		return new ArtworkImageKeys(thumbKey, mediumKey);
	}

	/**
	 * 원본 키에서 파생본 키를 만든다. {@code works/7/uuid.png} → {@code works/7/uuid-thumb.jpg}.
	 *
	 * <p>같은 접두사를 쓰므로 저장소에서 한 작품의 파일이 나란히 보인다. 확장자는 실제 형식과
	 * 맞춘다 — 저장소나 CDN 이 확장자로 content type 을 정하는 설정에서 어긋나면 안 된다.
	 */
	private static String derivativeKey(String originalKey, String suffix) {
		int dot = originalKey.lastIndexOf('.');
		int slash = originalKey.lastIndexOf('/');
		String base = dot > slash ? originalKey.substring(0, dot) : originalKey;
		return base + "-" + suffix + ".jpg";
	}

	private String objectKey(long creatorId, String contentType) {
		String extension = switch (normalizedContentType(contentType)) {
			case "image/png" -> ".png";
			case "image/jpeg" -> ".jpg";
			case "image/webp" -> ".webp";
			default -> throw new BusinessException(ArtworkErrorCode.UNSUPPORTED_IMAGE_TYPE);
		};
		return "works/" + creatorId + "/" + UUID.randomUUID() + extension;
	}

	private String normalizedContentType(String contentType) {
		if (contentType == null) return "";
		int parameter = contentType.indexOf(';');
		return (parameter < 0 ? contentType : contentType.substring(0, parameter)).trim().toLowerCase(Locale.ROOT);
	}

	private String trimToNull(String value) {
		if (value == null || value.isBlank()) return null;
		return value.trim();
	}
}
