package com.ssafy.aicc.artwork.domain;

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
@Table(name = "artworks")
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

	public String getImageOriginalFilename() {
		return imageOriginalFilename;
	}

	public OffsetDateTime getUploadExpiresAt() {
		return uploadExpiresAt;
	}

	public short getPrimaryStyleOverrideCount() {
		return primaryStyleOverrideCount;
	}
}
