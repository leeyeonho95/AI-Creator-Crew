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
@Table(name = "artwork_generation_metadata", schema = "artwork")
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

	/**
	 * 프롬프트를 누구에게 열지 다시 정한다. WRK-13
	 *
	 * <p>공개 범위와 가격은 <b>같이</b> 움직인다. 판매가 아닌데 가격이 남아 있으면 나중에
	 * 판매로 올렸을 때 사용자가 정한 적 없는 값으로 팔린다. 짝 검사는
	 * {@code ArtworkMetadataPolicy.promptPrice} 가 하고, 여기서는 받은 것을 그대로 적는다.
	 *
	 * <p><b>이미 열람권을 산 사람은 이 호출로 잃지 않아야 한다.</b> {@code PaidUnlock} 은
	 * 온체인이라 서버가 구매를 되돌릴 수 없다. 다만 구매자에게 본문을 내려주는 경로가
	 * 아직 서버에 없다(`ArtworkCatalogService` 는 {@code FOR_SALE} 이면 가격만 보낸다).
	 * 그 경로를 만들 때 <b>구매 이력이 공개 범위보다 우선</b>해야 한다.
	 */
	/**
	 * 출품할 때 화면이 고친 프롬프트·모델을 덮는다.
	 *
	 * <p><b>null 은 「안 고쳤다」는 뜻이다.</b> 생성 때 값을 지우지 않는다 — 화면은 두 칸을
	 * 비워 둔 채로도 출품할 수 있고, 그때 빈 값으로 덮으면 <b>무엇으로 만들었는지가
	 * 사라진다.</b> 되돌릴 방법이 없는 손실이다.
	 */
	public void overwriteGeneration(String prompt, String modelName) {
		if (prompt != null && !prompt.isBlank()) {
			this.prompt = prompt;
		}
		if (modelName != null && !modelName.isBlank()) {
			this.modelName = modelName;
		}
	}

	public void changePromptDisclosure(PromptVisibility visibility, BigInteger priceRaw) {
		if (visibility == null) {
			throw new IllegalArgumentException("prompt visibility is required");
		}
		this.promptVisibility = visibility;
		this.promptPriceRaw = priceRaw;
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

