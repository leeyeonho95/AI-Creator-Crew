package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkGenerationMetadata;
import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.PromptVisibility;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.domain.TagSource;
import com.ssafy.aicc.artwork.repository.ArtworkGenerationMetadataRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;
import com.ssafy.aicc.artwork.repository.TagRepository;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class ArtworkPersistenceTests {

	@Autowired
	private ArtworkRepository artworkRepository;

	@Autowired
	private ArtworkGenerationMetadataRepository metadataRepository;

	@Autowired
	private TagRepository tagRepository;

	@Autowired
	private ArtworkTagRepository artworkTagRepository;

	@Autowired
	private JdbcClient jdbcClient;

	@Test
	void appliesArtworkAndTagMigrationsOnce() {
		List<String> versions = jdbcClient.sql("""
				SELECT version
				FROM flyway_schema_history
				WHERE version IN ('2', '3') AND success
				ORDER BY installed_rank
				""")
				.query(String.class)
				.list();

		assertThat(versions).containsExactly("2", "3");
	}

	@Test
	void persistsArtworkMetadataStyleAndHashtag() {
		Long creatorId = createUser("gallery-creator");
		Artwork artwork = artworkRepository.saveAndFlush(pendingArtwork(creatorId, "works/creator/original.png"));
		metadataRepository.saveAndFlush(ArtworkGenerationMetadata.create(
				artwork,
				"city lights reflected on a rainy street",
				"aicc-image-model",
				"42",
				PromptVisibility.PRIVATE,
				null
		));

		Tag style = tagRepository.saveAndFlush(Tag.create(TagCategory.STYLE, "digital-art", "디지털 아트"));
		Tag hashtag = tagRepository.saveAndFlush(Tag.create(TagCategory.HASHTAG, "night-city", "야경"));
		artworkTagRepository.saveAllAndFlush(List.of(
				ArtworkTag.assign(artwork, style, true, TagSource.AI, new BigDecimal("0.9321")),
				ArtworkTag.assign(artwork, hashtag, false, TagSource.USER, null)
		));

		assertThat(metadataRepository.findById(artwork.getId()))
				.get()
				.extracting(ArtworkGenerationMetadata::getPromptVisibility)
				.isEqualTo(PromptVisibility.PRIVATE);
		assertThat(artworkTagRepository.findAllByIdArtworkId(artwork.getId()))
				.hasSize(2)
				.extracting(assignment -> assignment.getTag().getCategory())
				.containsExactlyInAnyOrder(TagCategory.STYLE, TagCategory.HASHTAG);
	}

	@Test
	void rejectsMoreThanOnePrimaryStyle() {
		Long creatorId = createUser("primary-style-creator");
		Artwork artwork = artworkRepository.saveAndFlush(pendingArtwork(creatorId, "works/primary/original.png"));
		Tag firstStyle = tagRepository.saveAndFlush(Tag.create(TagCategory.STYLE, "photo", "실사"));
		Tag secondStyle = tagRepository.saveAndFlush(Tag.create(TagCategory.STYLE, "anime", "애니메이션"));

		artworkTagRepository.saveAndFlush(
				ArtworkTag.assign(artwork, firstStyle, true, TagSource.AI, new BigDecimal("0.8000"))
		);

		assertThatThrownBy(() -> artworkTagRepository.saveAndFlush(
				ArtworkTag.assign(artwork, secondStyle, true, TagSource.USER, null)
		)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsForSalePromptWithoutPositivePrice() {
		Long creatorId = createUser("prompt-sale-creator");
		Artwork artwork = artworkRepository.saveAndFlush(pendingArtwork(creatorId, "works/prompt/original.png"));

		assertThatThrownBy(() -> metadataRepository.saveAndFlush(ArtworkGenerationMetadata.create(
				artwork,
				"a prompt offered for sale",
				"aicc-image-model",
				null,
				PromptVisibility.FOR_SALE,
				null
		))).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsDuplicateObjectKey() {
		Long creatorId = createUser("storage-key-creator");
		artworkRepository.saveAndFlush(pendingArtwork(creatorId, "works/shared/original.png"));

		assertThatThrownBy(() -> artworkRepository.saveAndFlush(
				pendingArtwork(creatorId, "works/shared/original.png")
		)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsDuplicateImageHashForSameCreator() {
		Long creatorId = createUser("duplicate-image-creator");
		Long anotherCreatorId = createUser("other-image-creator");
		String imageHash = "a".repeat(64);

		insertActiveArtwork(creatorId, "works/hash/first.png", imageHash);
		insertActiveArtwork(anotherCreatorId, "works/hash/other-user.png", imageHash);

		assertThatThrownBy(() -> insertActiveArtwork(
				creatorId,
				"works/hash/duplicate.png",
				imageHash
		)).isInstanceOf(DataIntegrityViolationException.class);
	}

	private Artwork pendingArtwork(Long creatorId, String objectKey) {
		return Artwork.createPending(
				creatorId,
				"비 오는 도시",
				"차가운 도시의 밤을 표현했다.",
				objectKey,
				"original.png",
				OffsetDateTime.now().plusMinutes(15)
		);
	}

	private Long createUser(String nickname) {
		return jdbcClient.sql("""
				INSERT INTO users (nickname)
				VALUES (:nickname)
				RETURNING id
				""")
				.param("nickname", nickname)
				.query(Long.class)
				.single();
	}

	private Long insertActiveArtwork(Long creatorId, String objectKey, String imageHash) {
		return jdbcClient.sql("""
				INSERT INTO artworks (
				    creator_id,
				    title,
				    status,
				    image_object_key,
				    image_content_type,
				    image_size_bytes,
				    image_width,
				    image_height,
				    image_sha256_hash,
				    upload_expires_at,
				    upload_completed_at
				)
				VALUES (
				    :creatorId,
				    'hash test artwork',
				    'ACTIVE',
				    :objectKey,
				    'image/png',
				    1048576,
				    1024,
				    1024,
				    :imageHash,
				    CURRENT_TIMESTAMP + INTERVAL '15 minutes',
				    CURRENT_TIMESTAMP
				)
				RETURNING id
				""")
				.param("creatorId", creatorId)
				.param("objectKey", objectKey)
				.param("imageHash", imageHash)
				.query(Long.class)
				.single();
	}
}
