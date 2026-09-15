package com.ssafy.aicc.artwork.domain;

import java.math.BigInteger;
import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "artwork_generation_metadata")
public class ArtworkGenerationMetadata {

	@Id
	@Column(name = "artwork_id")
	private Long artworkId;

	@MapsId
	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "artwork_id", nullable = false)
	private Artwork artwork;

	@Column(nullable = false, columnDefinition = "text")
	private String prompt;

	@Column(name = "model_name", nullable = false, length = 150)
	private String modelName;

	@Column(length = 100)
	private String seed;

	@Enumerated(EnumType.STRING)
	@Column(name = "prompt_visibility", nullable = false, length = 20)
	private PromptVisibility promptVisibility;

	@Column(name = "prompt_price_raw", precision = 78, scale = 0)
	private BigInteger promptPriceRaw;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	protected ArtworkGenerationMetadata() {
	}

	private ArtworkGenerationMetadata(
			Artwork artwork,
			String prompt,
			String modelName,
			String seed,
			PromptVisibility promptVisibility,
			BigInteger promptPriceRaw
	) {
		this.artwork = artwork;
		this.prompt = prompt;
		this.modelName = modelName;
		this.seed = seed;
		this.promptVisibility = promptVisibility;
		this.promptPriceRaw = promptPriceRaw;
	}

	public static ArtworkGenerationMetadata create(
			Artwork artwork,
			String prompt,
			String modelName,
			String seed,
			PromptVisibility promptVisibility,
			BigInteger promptPriceRaw
	) {
		return new ArtworkGenerationMetadata(
				artwork,
				prompt,
				modelName,
				seed,
				promptVisibility,
				promptPriceRaw
		);
	}

	public Long getArtworkId() {
		return artworkId;
	}

	public String getPrompt() {
		return prompt;
	}

	public String getModelName() {
		return modelName;
	}

	public String getSeed() {
		return seed;
	}

	public PromptVisibility getPromptVisibility() {
		return promptVisibility;
	}

	public BigInteger getPromptPriceRaw() {
		return promptPriceRaw;
	}
}

