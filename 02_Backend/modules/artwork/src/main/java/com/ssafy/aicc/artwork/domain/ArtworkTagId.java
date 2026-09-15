package com.ssafy.aicc.artwork.domain;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class ArtworkTagId implements Serializable {

	@Column(name = "artwork_id")
	private Long artworkId;

	@Column(name = "tag_id")
	private Long tagId;

	protected ArtworkTagId() {
	}

	public ArtworkTagId(Long artworkId, Long tagId) {
		this.artworkId = artworkId;
		this.tagId = tagId;
	}

	public Long getArtworkId() {
		return artworkId;
	}

	public Long getTagId() {
		return tagId;
	}

	@Override
	public boolean equals(Object object) {
		if (this == object) {
			return true;
		}
		if (!(object instanceof ArtworkTagId that)) {
			return false;
		}
		return Objects.equals(artworkId, that.artworkId) && Objects.equals(tagId, that.tagId);
	}

	@Override
	public int hashCode() {
		return Objects.hash(artworkId, tagId);
	}
}

