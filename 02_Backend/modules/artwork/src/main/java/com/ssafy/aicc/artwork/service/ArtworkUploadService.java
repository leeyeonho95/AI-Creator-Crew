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

	private final ArtworkRepository artworkRepository;
	private final ArtworkGenerationMetadataRepository metadataRepository;
	private final ArtworkTagRepository artworkTagRepository;
	private final TagRepository tagRepository;
	private final ArtworkObjectStorage objectStorage;
	private final ArtworkImageInspector imageInspector;
	private final ArtworkImageUrlResolver imageUrlResolver;
	private final ArtworkUploadCompletionTransaction completionTransaction;

	public ArtworkUploadService(
			ArtworkRepository artworkRepository,
			ArtworkGenerationMetadataRepository metadataRepository,
			ArtworkTagRepository artworkTagRepository,
			TagRepository tagRepository,
			ArtworkObjectStorage objectStorage,
			ArtworkImageInspector imageInspector,
			ArtworkImageUrlResolver imageUrlResolver,
			ArtworkUploadCompletionTransaction completionTransaction
	) {
		this.artworkRepository = artworkRepository;
		this.metadataRepository = metadataRepository;
		this.artworkTagRepository = artworkTagRepository;
		this.tagRepository = tagRepository;
		this.objectStorage = objectStorage;
		this.imageInspector = imageInspector;
		this.imageUrlResolver = imageUrlResolver;
		this.completionTransaction = completionTransaction;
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
		Artwork completed = completionTransaction.complete(creatorId, artworkId, image);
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
		return new CompleteWorkUploadResponse(
				String.valueOf(artwork.getId()),
				artwork.getStatus().name(),
				imageUrlResolver.resolve(artwork.getImageObjectKey()),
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

	private List<Tag> hashtags(List<String> values) {
		LinkedHashSet<String> codes = new LinkedHashSet<>();
		values.stream().map(this::normalizeHashtag).forEach(codes::add);
		if (codes.size() != values.size()) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "Hashtag는 중복될 수 없습니다.");
		}
		return codes.stream()
				.map(code -> tagRepository.findByCategoryAndCode(TagCategory.HASHTAG, code)
						.orElseGet(() -> tagRepository.save(Tag.create(TagCategory.HASHTAG, code, code))))
				.toList();
	}

	private BigInteger promptPrice(PromptVisibility visibility, String rawPrice) {
		if (visibility != PromptVisibility.FOR_SALE) {
			if (rawPrice != null && !rawPrice.isBlank()) {
				throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "판매 Prompt가 아니면 가격을 지정할 수 없습니다.");
			}
			return null;
		}
		try {
			BigInteger price = new BigInteger(rawPrice == null ? "" : rawPrice);
			if (price.signum() <= 0) throw new NumberFormatException();
			return price;
		} catch (NumberFormatException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "판매 Prompt 가격은 양의 정수여야 합니다.");
		}
	}

	private String normalizeHashtag(String value) {
		String code = value.trim();
		if (code.startsWith("#")) code = code.substring(1);
		code = code.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
		if (code.isBlank() || code.contains(",") || code.contains(".")) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "Hashtag 형식이 올바르지 않습니다.");
		}
		return code;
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
