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
@Table(name = "tags")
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
