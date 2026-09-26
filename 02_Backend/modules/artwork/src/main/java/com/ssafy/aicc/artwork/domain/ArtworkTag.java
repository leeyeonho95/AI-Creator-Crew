package com.ssafy.aicc.artwork.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

@Entity
@Table(name = "artwork_tags", schema = "artwork")
public class ArtworkTag {

	@EmbeddedId
	private ArtworkTagId id;

	@MapsId("artworkId")
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "artwork_id", nullable = false)
	private Artwork artwork;

	@MapsId("tagId")
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "tag_id", nullable = false)
	private Tag tag;

	@Column(name = "primary_style", nullable = false)
	private boolean primaryStyle;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private TagSource source;

	@Column(precision = 5, scale = 4)
	private BigDecimal confidence;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	protected ArtworkTag() {
	}

	private ArtworkTag(
			Artwork artwork,
			Tag tag,
			boolean primaryStyle,
			TagSource source,
			BigDecimal confidence
	) {
		this.artwork = artwork;
		this.tag = tag;
		this.primaryStyle = primaryStyle;
		this.source = source;
		this.confidence = confidence;
	}

	public static ArtworkTag assign(
			Artwork artwork,
			Tag tag,
			boolean primaryStyle,
			TagSource source,
			BigDecimal confidence
	) {
		return new ArtworkTag(artwork, tag, primaryStyle, source, confidence);
	}

	public ArtworkTagId getId() {
		return id;
	}

	public Artwork getArtwork() {
		return artwork;
	}

	public Tag getTag() {
		return tag;
	}

	public boolean isPrimaryStyle() {
		return primaryStyle;
	}

	public TagSource getSource() {
		return source;
	}

	public BigDecimal getConfidence() {
		return confidence;
	}
}

