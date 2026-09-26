package com.ssafy.aicc.artwork.domain;

import java.math.BigInteger;
import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "artworks", schema = "artwork")
public class Artwork {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "creator_id", nullable = false)
	private Long creatorId;

	@Column(nullable = false, length = 150)
	private String title;

	@Column(name = "intention_description", length = 500)
	private String intentionDescription;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private ArtworkStatus status;

	@Column(nullable = false)
	private boolean hidden;

	@Column(name = "hidden_at")
	private OffsetDateTime hiddenAt;

	@Column(name = "image_object_key", nullable = false, length = 1024)
	private String imageObjectKey;

	/**
	 * 격자 화면용 파생본(긴 변 512px JPEG)의 objectKey. URL 이 아니다 — Presigned URL 은 수명이 짧다.
	 *
	 * <p><b>null 일 수 있다.</b> V20 이전에 올라온 작품에는 없고, 파생 생성이 실패해도 등록은 막지
	 * 않는다. 읽는 쪽은 비어 있으면 원본으로 떨어진다.
	 */
	@Column(name = "image_thumb_object_key", length = 1024)
	private String imageThumbObjectKey;

	/** 한 장을 크게 보는 화면용 파생본(긴 변 1024px JPEG)의 objectKey. 위와 같은 이유로 nullable 이다. */
	@Column(name = "image_medium_object_key", length = 1024)
	private String imageMediumObjectKey;

	@Column(name = "image_original_filename", length = 255)
	private String imageOriginalFilename;

	@Column(name = "image_content_type", length = 100)
	private String imageContentType;

	@Column(name = "image_size_bytes")
	private Long imageSizeBytes;

	@Column(name = "image_width")
	private Integer imageWidth;

	@Column(name = "image_height")
	private Integer imageHeight;

	@Column(name = "image_sha256_hash", length = 64)
	private String imageSha256Hash;

	@Column(name = "upload_expires_at", nullable = false)
	private OffsetDateTime uploadExpiresAt;

	@Column(name = "upload_completed_at")
	private OffsetDateTime uploadCompletedAt;

	@Column(name = "primary_style_override_count", nullable = false)
	private short primaryStyleOverrideCount;

	@Column(name = "declared_style_tag_id")
	private Long declaredStyleTagId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ArtworkOrigin origin;

	@Column(name = "image_keccak256_hash", length = 64)
	private String imageKeccak256Hash;

	@Column(name = "onchain_work_id", precision = 78, scale = 0)
	private BigInteger onchainWorkId;

	@Column(name = "onchain_confirmed_at")
	private OffsetDateTime onchainConfirmedAt;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	protected Artwork() {
	}

	private Artwork(
			Long creatorId,
			String title,
			String intentionDescription,
			String imageObjectKey,
			String imageOriginalFilename,
			OffsetDateTime uploadExpiresAt
	) {
		this.creatorId = creatorId;
		this.title = title;
		this.intentionDescription = intentionDescription;
		this.status = ArtworkStatus.UPLOAD_PENDING;
		this.imageObjectKey = imageObjectKey;
		this.imageOriginalFilename = imageOriginalFilename;
		this.uploadExpiresAt = uploadExpiresAt;
		this.origin = ArtworkOrigin.UPLOADED;
	}

	public static Artwork createPending(
			Long creatorId,
			String title,
			String intentionDescription,
			String imageObjectKey,
			String imageOriginalFilename,
			OffsetDateTime uploadExpiresAt
	) {
		return new Artwork(
				creatorId,
				title,
				intentionDescription,
				imageObjectKey,
				imageOriginalFilename,
				uploadExpiresAt
		);
	}

	public static Artwork createGeneratedPending(
			Long creatorId,
			String title,
			String intentionDescription,
			String imageObjectKey,
			String imageOriginalFilename,
			OffsetDateTime uploadExpiresAt
	) {
		Artwork artwork = createPending(
				creatorId, title, intentionDescription, imageObjectKey, imageOriginalFilename, uploadExpiresAt);
		artwork.origin = ArtworkOrigin.GENERATED;
		return artwork;
	}

	public static Artwork createPending(
			Long creatorId,
			String title,
			String intentionDescription,
			String imageObjectKey,
			String imageOriginalFilename,
			String declaredContentType,
			Long declaredSizeBytes,
			OffsetDateTime uploadExpiresAt
	) {
		Artwork artwork = createPending(
				creatorId, title, intentionDescription, imageObjectKey, imageOriginalFilename, uploadExpiresAt);
		artwork.imageContentType = declaredContentType;
		artwork.imageSizeBytes = declaredSizeBytes;
		return artwork;
	}

	public void completeUpload(
			String contentType,
			long sizeBytes,
			int width,
			int height,
			String sha256,
			String keccak256,
			OffsetDateTime completedAt
	) {
		if (status != ArtworkStatus.UPLOAD_PENDING) {
			throw new IllegalStateException("only pending artwork can complete upload");
		}
		this.imageContentType = contentType;
		this.imageSizeBytes = sizeBytes;
		this.imageWidth = width;
		this.imageHeight = height;
		this.imageSha256Hash = sha256;
		this.imageKeccak256Hash = requireHash(keccak256);
		this.uploadCompletedAt = completedAt;
		this.status = ArtworkStatus.ANALYSIS_PENDING;
	}

	public void declareStyle(Long styleTagId) {
		if (status != ArtworkStatus.UPLOAD_PENDING) {
			throw new IllegalStateException("only pending artwork can declare style");
		}
		if (styleTagId == null) {
			throw new IllegalArgumentException("styleTagId is required");
		}
		this.declaredStyleTagId = styleTagId;
	}

	/**
	 * 갤러리에서 감춘다. 스튜디오 생성물이 출품 전까지 이 상태다.
	 *
	 * <p>{@code hidden} 과 {@code hiddenAt} 은 같이 움직여야 한다 — {@code ck_artworks_hidden_at}
	 * 이 둘의 짝을 강제한다.
	 */
	public void hide(OffsetDateTime at) {
		this.hidden = true;
		this.hiddenAt = at;
	}

	/**
	 * 스튜디오에서 만든 그림을 출품한다(`docs/스튜디오_출품_계획.md`).
	 *
	 * <p><b>본질은 숨김을 푸는 것이다.</b> 생성물은 만들어질 때 {@link #hide} 로 감춰진다 —
	 * 그러지 않으면 {@code GET /api/works/{id}/download} 가 permitAll 이라 소각도 판정도
	 * 거치기 전에 순차 id 를 찍어 본 제3자가 원본을 내려받는다. 출품이 그 문을 연다.
	 *
	 * <p>{@code status} 는 건드리지 않는다. 분석이 아직 안 끝났으면
	 * {@code AiAnalysisResultService} 가 나중에 옮긴다 — 여기서 손대면 두 곳이 같은 칸을
	 * 다투게 된다.
	 *
	 * <p>{@link #declareStyle} 을 쓸 수 없어 따로 둔다. 저쪽은 {@code UPLOAD_PENDING} 에서
	 * <b>올리기 전에 스스로 신고하는</b> 값이고, 이쪽은 이미 올라간 그림에 <b>AI 가 정한</b>
	 * 화풍을 적는 것이다. 출발 상태도 의미도 다르다.
	 *
	 * @param title 올리는 사람이 붙인 이름. <b>안 보냈으면 안 바꾼다</b> — 생성 때
	 *              프롬프트가 들어가 있고, 빈 값으로 덮으면 {@code NOT NULL} 을 어긴다
	 * @param styleTagId AI 가 정한 대표 화풍. 화면이 그대로 돌려보낸다 — 사용자는 못 고른다
	 * @param description 작품 설명. 안 썼으면 null
	 */
	public void submitGenerated(
			String title, Long styleTagId, String description, OffsetDateTime at) {
		if (origin != ArtworkOrigin.GENERATED) {
			throw new IllegalStateException("only generated artwork can be submitted this way");
		}
		this.hidden = false;
		// ck_artworks_hidden_at 이 둘의 짝을 강제한다. 푸는 쪽도 같이 비워야 한다.
		this.hiddenAt = null;
		if (title != null && !title.isBlank()) {
			this.title = title;
		}
		if (styleTagId != null) {
			this.declaredStyleTagId = styleTagId;
		}
		this.intentionDescription = description;
	}

	public void refreshUploadExpiration(OffsetDateTime expiresAt) {
		if (status != ArtworkStatus.UPLOAD_PENDING) {
			throw new IllegalStateException("only pending artwork can refresh upload expiration");
		}
		if (expiresAt == null) {
			throw new IllegalArgumentException("upload expiration is required");
		}
		this.uploadExpiresAt = expiresAt;
	}

	public void changeHidden(boolean hidden, OffsetDateTime changedAt) {
		if (status != ArtworkStatus.ACTIVE) {
			throw new IllegalStateException("only active artwork can change visibility");
		}
		if (this.hidden == hidden) {
			return;
		}
		this.hidden = hidden;
		this.hiddenAt = hidden ? changedAt : null;
	}

	/**
	 * 의도 설명을 다시 쓴다. WRK-09
	 *
	 * <p>빈 문자열은 {@code null} 로 내린다 — 컬럼이 nullable 이고, 화면은 값이 없을 때
	 * 설명 칸째 그리지 않는다. 빈 문자열을 넣으면 칸만 남고 내용이 없는 상태가 된다.
	 *
	 * <p>길이는 {@code varchar(500)} 이 막는다. 넘겨서 부르면 저장 시점에 터지므로
	 * 요청 DTO 에서 {@code @Size(max = 500)} 로 먼저 센다.
	 */
	public void changeIntentionDescription(String description) {
		if (status != ArtworkStatus.ACTIVE) {
			throw new IllegalStateException("only active artwork can change description");
		}
		String trimmed = description == null ? null : description.trim();
		this.intentionDescription = trimmed == null || trimmed.isEmpty() ? null : trimmed;
	}

	public Long getId() {
		return id;
	}

	public Long getCreatorId() {
		return creatorId;
	}

	public String getTitle() {
		return title;
	}

	public String getIntentionDescription() {
		return intentionDescription;
	}

	public ArtworkStatus getStatus() {
		return status;
	}

	public boolean isHidden() {
		return hidden;
	}

	public String getImageObjectKey() {
		return imageObjectKey;
	}

	public String getImageThumbObjectKey() {
		return imageThumbObjectKey;
	}

	public String getImageMediumObjectKey() {
		return imageMediumObjectKey;
	}

	/**
	 * 파생본 키를 붙인다. 업로드 완료 트랜잭션에서 한 번만 부른다.
	 *
	 * <p>둘 다 채우거나 둘 다 비워 둔다. 하나만 있는 상태를 허용하면 읽는 쪽이 매번
	 * 「어느 쪽이 있나」를 따져야 한다 — 파생은 한 번의 디코딩에서 같이 나오므로 그럴 일이 없다.
	 */
	public void attachImageDerivatives(String thumbObjectKey, String mediumObjectKey) {
		if ((thumbObjectKey == null) != (mediumObjectKey == null)) {
			throw new IllegalArgumentException("image derivatives must be set together");
		}
		this.imageThumbObjectKey = thumbObjectKey;
		this.imageMediumObjectKey = mediumObjectKey;
	}

	public String getImageOriginalFilename() {
		return imageOriginalFilename;
	}

	public String getImageContentType() {
		return imageContentType;
	}

	public Long getImageSizeBytes() {
		return imageSizeBytes;
	}

	public Integer getImageWidth() {
		return imageWidth;
	}

	public Integer getImageHeight() {
		return imageHeight;
	}

	public String getImageSha256Hash() {
		return imageSha256Hash;
	}

	public OffsetDateTime getUploadExpiresAt() {
		return uploadExpiresAt;
	}

	public short getPrimaryStyleOverrideCount() {
		return primaryStyleOverrideCount;
	}

	public Long getDeclaredStyleTagId() {
		return declaredStyleTagId;
	}

	public ArtworkOrigin getOrigin() {
		return origin;
	}

	public String getImageKeccak256Hash() {
		return imageKeccak256Hash;
	}

	public BigInteger getOnchainWorkId() {
		return onchainWorkId;
	}

	public OffsetDateTime getOnchainConfirmedAt() {
		return onchainConfirmedAt;
	}

	public void recordOnchainRegistration(BigInteger workId, OffsetDateTime confirmedAt) {
		if (workId == null || workId.signum() <= 0) {
			throw new IllegalArgumentException("onchain work id must be greater than zero");
		}
		if (confirmedAt == null) {
			throw new IllegalArgumentException("onchain confirmation time is required");
		}
		if (onchainWorkId != null && !onchainWorkId.equals(workId)) {
			throw new IllegalStateException("artwork is already linked to a different onchain work");
		}
		if (onchainWorkId == null) {
			onchainWorkId = workId;
			onchainConfirmedAt = confirmedAt;
		}
	}

	public void recordImageKeccak256Hash(String hash) {
		String normalized = requireHash(hash);
		if (imageKeccak256Hash != null && !imageKeccak256Hash.equals(normalized)) {
			throw new IllegalStateException("image Keccak-256 hash cannot be changed");
		}
		imageKeccak256Hash = normalized;
	}

	private static String requireHash(String hash) {
		if (hash == null || !hash.matches("^[0-9a-f]{64}$")) {
			throw new IllegalArgumentException("Keccak-256 hash must be 64 lowercase hex characters");
		}
		return hash;
	}

	public void applyModeration(ArtworkStatus nextStatus) {
		if (status != ArtworkStatus.ANALYSIS_PENDING ||
				(nextStatus != ArtworkStatus.ACTIVE && nextStatus != ArtworkStatus.REVIEW_NEEDED
						&& nextStatus != ArtworkStatus.REJECTED)) {
			throw new IllegalStateException("invalid AI analysis transition");
		}
		status = nextStatus;
	}

	/**
	 * 관리자 검수 결과를 반영한다(SC-30).
	 *
	 * <p>{@link #applyModeration}과 <b>출발점이 다르다.</b> 저쪽은 AI 가
	 * {@code ANALYSIS_PENDING} 을 옮기는 1차 판정이고, 이쪽은 그 결과 보류된
	 * {@code REVIEW_NEEDED} 를 사람이 매듭짓는 2차 판정이다. 한 메서드로 합치면
	 * 「AI 가 REVIEW_NEEDED 를 ACTIVE 로 되돌린다」 같은 전이까지 열린다.
	 *
	 * <p>되돌리기는 없다. 이미 {@code ACTIVE} 이거나 {@code REJECTED} 인 작품을 다시
	 * 판정하려 하면 던진다 — 공개된 작품을 조용히 내리거나 되살리는 길을 여기 두지 않는다.
	 */
	public void applyReviewDecision(ArtworkStatus nextStatus) {
		if (status != ArtworkStatus.REVIEW_NEEDED
				|| (nextStatus != ArtworkStatus.ACTIVE && nextStatus != ArtworkStatus.REJECTED)) {
			throw new IllegalStateException("invalid admin review transition");
		}
		status = nextStatus;
	}
}
