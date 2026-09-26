package com.ssafy.aicc.artwork.domain;

import java.time.OffsetDateTime;
import java.util.Objects;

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
@Table(name = "tags", schema = "artwork")
public class Tag {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private TagCategory category;

	@Column(nullable = false, length = 100)
	private String code;

	@Column(name = "display_name", nullable = false, length = 100)
	private String displayName;

	@Column(name = "sort_order")
	private Integer sortOrder;

	@Column(name = "parent_id")
	private Long parentId;

	@Column(name = "taxonomy_version", length = 50)
	private String taxonomyVersion;

	@Column(nullable = false)
	private boolean active;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	protected Tag() {
	}

	private Tag(TagCategory category, String code, String displayName) {
		this.category = category;
		this.code = code;
		this.displayName = displayName;
		this.active = true;
	}

	public static Tag create(TagCategory category, String code, String displayName) {
		return new Tag(category, code, displayName);
	}

	public static Tag createStyle(String code, String displayName, int sortOrder) {
		Tag tag = new Tag(TagCategory.STYLE, code, displayName);
		tag.sortOrder = sortOrder;
		return tag;
	}

	public static Tag createTaxonomy(
			TagCategory category,
			String code,
			String displayName,
			int sortOrder,
			Long parentId,
			String taxonomyVersion
	) {
		if (category == TagCategory.HASHTAG) {
			throw new IllegalArgumentException("taxonomy tag category must not be HASHTAG");
		}
		Tag tag = new Tag(category, code, displayName);
		tag.applyTaxonomy(displayName, sortOrder, parentId, taxonomyVersion);
		return tag;
	}

	public void synchronizeTaxonomy(
			String displayName,
			int sortOrder,
			Long parentId,
			String taxonomyVersion
	) {
		if (category == TagCategory.HASHTAG) {
			throw new IllegalStateException("HASHTAG cannot be synchronized from AI vocabulary");
		}
		if (!this.displayName.equals(displayName) || !Objects.equals(this.parentId, parentId)) {
			throw new IllegalStateException("taxonomy code cannot change its meaning: " + code);
		}
		applyTaxonomy(displayName, sortOrder, parentId, taxonomyVersion);
		this.active = true;
	}

	/**
	 * 관리자가 화풍을 켜고 끈다(ADM-06).
	 *
	 * <p><b>STYLE 만 바꾼다.</b> 해시태그와 AI 분류 어휘는 각자 다른 경로가 관리한다 -
	 * {@code deactivateTaxonomy} 가 그 자리다.
	 *
	 * <p><b>삭제는 만들지 않는다.</b> 화풍을 지우면 그 화풍에 쌓인 레이팅과 시즌 기록이 갈 곳이
	 * 없다. 비활성은 새 작품이 그 화풍을 고르지 못하게 할 뿐 지난 기록을 건드리지 않는다.
	 */
	public void changeStyleActive(boolean active) {
		if (category != TagCategory.STYLE) {
			throw new IllegalStateException("only STYLE can be toggled by admin: " + code);
		}
		this.active = active;
	}

	public void deactivateTaxonomy() {
		if (category == TagCategory.HASHTAG) {
			throw new IllegalStateException("HASHTAG cannot be deactivated by AI vocabulary");
		}
		this.active = false;
	}

	public void prepareTaxonomySortOrder(int temporarySortOrder) {
		if (category == TagCategory.HASHTAG) {
			throw new IllegalStateException("HASHTAG cannot be reordered by AI vocabulary");
		}
		if (temporarySortOrder < 0) {
			throw new IllegalArgumentException("temporarySortOrder must not be negative");
		}
		this.sortOrder = temporarySortOrder;
	}

	private void applyTaxonomy(String displayName, int sortOrder, Long parentId, String taxonomyVersion) {
		if (displayName == null || displayName.isBlank()) {
			throw new IllegalArgumentException("displayName must not be blank");
		}
		if (sortOrder < 0) {
			throw new IllegalArgumentException("sortOrder must not be negative");
		}
		if (taxonomyVersion == null || taxonomyVersion.isBlank()) {
			throw new IllegalArgumentException("taxonomyVersion must not be blank");
		}
		this.displayName = displayName;
		this.sortOrder = sortOrder;
		this.parentId = parentId;
		this.taxonomyVersion = taxonomyVersion;
	}

	public Long getId() {
		return id;
	}

	public TagCategory getCategory() {
		return category;
	}

	public String getCode() {
		return code;
	}

	public String getDisplayName() {
		return displayName;
	}

	public Integer getSortOrder() {
		return sortOrder;
	}

	public Long getParentId() {
		return parentId;
	}

	public String getTaxonomyVersion() {
		return taxonomyVersion;
	}

	public boolean isActive() {
		return active;
	}
}
