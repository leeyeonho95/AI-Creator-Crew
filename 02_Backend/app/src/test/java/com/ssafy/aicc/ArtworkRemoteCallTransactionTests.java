package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.ssafy.aicc.artwork.service.ArtworkRatingLookup;
import com.ssafy.aicc.artwork.service.MyArtworkQuery;

/**
 * 작품 상세·Rating 순 목록·내 출품작이 Rating·출품작 포트를 부르는 동안 DB 트랜잭션을 열고 있지 않다(3b 마일스톤 🔴).
 * artwork-service 에서는 이 포트들이 원격 호출이라, 트랜잭션 안에서 기다리면 원격이 느릴 때 커넥션 풀이 마른다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ArtworkRemoteCallTransactionTests {

	private static final List<Boolean> TRANSACTION_OPEN = new CopyOnWriteArrayList<>();

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ArtworkRatingLookup ratings;

	@MockitoBean
	private MyArtworkQuery myArtworks;

	private long creatorId;
	private long artworkId;

	@BeforeEach
	void seed() {
		TRANSACTION_OPEN.clear();
		when(ratings.findSummary(anyLong())).thenAnswer(call -> {
			TRANSACTION_OPEN.add(TransactionSynchronizationManager.isActualTransactionActive());
			return Optional.empty();
		});
		when(ratings.findRankEligible(any(), any(), any(), anyInt())).thenAnswer(call -> {
			TRANSACTION_OPEN.add(TransactionSynchronizationManager.isActualTransactionActive());
			return new ArtworkRatingLookup.RatedPage(List.of(), null, false, 0);
		});
		when(myArtworks.findSubmitted(anyLong(), any(), any(), anyInt(), anyInt())).thenAnswer(call -> {
			TRANSACTION_OPEN.add(TransactionSynchronizationManager.isActualTransactionActive());
			return new MyArtworkQuery.Page(List.of(), 0);
		});
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		creatorId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id").param("n", "tx" + suffix)
				.query(Long.class).single();
		artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, image_object_key, image_content_type, image_size_bytes,
				    image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
				VALUES (:creatorId, '트랜잭션', 'ACTIVE', 'UPLOADED', false, :key, 'image/png', 1048576, 1024, 1024,
				        :hash, now() + interval '15 minutes', now())
				RETURNING id
				""").param("creatorId", creatorId).param("key", "works/tx/" + suffix + ".png")
				.param("hash", (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", ""))
				.query(Long.class).single();
		long styleId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true ORDER BY id LIMIT 1")
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleId).update();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", creatorId).update();
	}

	@Test
	void callsTheRatingPortsOutsideAnyTransaction() throws Exception {
		mockMvc.perform(get("/api/works/{id}", artworkId)).andExpect(status().isOk());
		mockMvc.perform(get("/api/works").param("sort", "rating")).andExpect(status().isOk());
		mockMvc.perform(get("/api/users/me/works").with(authentication(new UsernamePasswordAuthenticationToken(
						new AdminArtworkReviewApiTests.TestPrincipal(creatorId), null,
						List.of(new SimpleGrantedAuthority("ROLE_USER"))))))
				.andExpect(status().isOk());

		assertThat(TRANSACTION_OPEN).hasSize(3).containsOnly(false);
	}
}
