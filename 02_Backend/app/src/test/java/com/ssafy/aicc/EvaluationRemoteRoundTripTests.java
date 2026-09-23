package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.artwork.remote.EvaluationRemoteTestAccess;
import com.ssafy.aicc.artwork.service.ArtworkRatingLookup;
import com.ssafy.aicc.artwork.service.PromptUnlockLookup;
import com.ssafy.aicc.common.error.BusinessException;

/**
 * artwork-service 의 원격 포트 구현이 app 의 JDBC 구현과 <b>같은 값</b>을 내는가(MSA 3b). 실제 app 을 임의
 * 포트로 띄우고, 원격 구현을 그 주소로 만들어 같은 질문을 두 쪽에 던진다. 공개 규칙(RTG-02·04)을 원격 쪽이 다시
 * 짜지 않으므로 값이 하나라도 다르면 계약이 깨진 것이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "AICC_SERVICE_INTERNAL_KEY=round-trip-key")
class EvaluationRemoteRoundTripTests {

	private static final String KEY = "round-trip-key";

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private ArtworkRatingLookup localRatings;

	@Autowired
	private PromptUnlockLookup localUnlocks;

	private ArtworkRatingLookup remoteRatings;
	private PromptUnlockLookup remoteUnlocks;

	private long creatorId;
	private long buyerId;
	private long styleId;
	private final List<Long> artworks = new ArrayList<>();

	@BeforeEach
	void seed() {
		EvaluationRemoteTestAccess remote = client("http://127.0.0.1:" + port, KEY);
		remoteRatings = remote.ratings();
		remoteUnlocks = remote.unlocks();

		String suffix = UUID.randomUUID().toString().substring(0, 6);
		creatorId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id").param("n", "rt" + suffix)
				.query(Long.class).single();
		buyerId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id").param("n", "rb" + suffix)
				.query(Long.class).single();
		styleId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true ORDER BY id LIMIT 1")
				.query(Long.class).single();
		// 경기 25·12·0 회, 숨김 하나
		artworks.add(artwork("스물다섯", false, 25, 1_350_000));
		artworks.add(artwork("열둘", false, 12, 1_100_000));
		artworks.add(artwork("없음", false, 0, 0));
		artworks.add(artwork("숨김", true, 30, 1_500_000));
		jdbc.sql("""
				INSERT INTO artwork_generation_metadata (artwork_id, prompt, model_name, prompt_visibility, prompt_price_raw)
				VALUES (:id, '판매 프롬프트', 'm', 'FOR_SALE', 3)
				""").param("id", artworks.get(0)).update();
		jdbc.sql("INSERT INTO prompt_unlocks (artwork_id, buyer_id, seller_id, price) VALUES (:a, :b, :s, 3)")
				.param("a", artworks.get(0)).param("b", buyerId).param("s", creatorId).update();
	}

	@AfterEach
	void cleanUp() {
		for (long id : artworks) {
			jdbc.sql("DELETE FROM prompt_unlocks WHERE artwork_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(id)).update();
			jdbc.sql("DELETE FROM artwork_event_state WHERE artwork_id = :id").param("id", id).update();
		}
		jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", List.of(creatorId, buyerId)).update();
	}

	@Test
	void ratingSummariesMatchTheLocalLookup() {
		for (long id : artworks) {
			assertThat(remoteRatings.findSummary(id)).as("summary %d", id).isEqualTo(localRatings.findSummary(id));
			assertThat(remoteRatings.hasAnyMatch(id)).as("hasAnyMatch %d", id).isEqualTo(localRatings.hasAnyMatch(id));
		}
		assertThat(remoteRatings.findSummary(Long.MAX_VALUE)).isEmpty();
		// 비교가 빈 값끼리의 일치가 아니게: 25경기 작품은 점수·순위가 있다
		assertThat(remoteRatings.findSummary(artworks.get(0))).get()
				.satisfies(summary -> assertThat(summary.styleRank()).isNotNull());
	}

	/** 커서를 주고받으며 끝까지 넘겨도 같은 순서다. 해시태그에 URL 예약 문자가 있어도 그대로 간다 */
	@Test
	void rankEligiblePagesMatchTheLocalLookup() {
		String cursor = null;
		int pages = 0;
		do {
			ArtworkRatingLookup.RatedPage local = localRatings.findRankEligible(styleId, List.of(), cursor, 1);
			ArtworkRatingLookup.RatedPage remote = remoteRatings.findRankEligible(styleId, List.of(), cursor, 1);
			assertThat(remote).isEqualTo(local);
			cursor = local.nextCursor();
			pages++;
		} while (cursor != null && pages < 50);
		assertThat(remoteRatings.findRankEligible(styleId, List.of(), null, 50).artworkIds()).contains(artworks.get(0));
		assertThat(remoteRatings.findRankEligible(null, List.of("a&b=c#d", "노을 %20"), null, 5))
				.isEqualTo(localRatings.findRankEligible(null, List.of("a&b=c#d", "노을 %20"), null, 5));
	}

	/** 내 작품 목록에 붙이는 번호별 숫자. 순위를 물은 번호만 순위가 오고, 경기 0회는 빠진다. 500개 넘게 물어도 나눠 보낸다 */
	@Test
	void standingsMatchTheLocalLookup() {
		List<Long> ranked = List.of(artworks.get(0), artworks.get(3));
		assertThat(remoteRatings.findStandings(artworks, ranked))
				.isEqualTo(localRatings.findStandings(artworks, ranked))
				.containsOnlyKeys(artworks.get(0), artworks.get(1), artworks.get(3));
		assertThat(remoteRatings.findStandings(artworks, ranked).get(artworks.get(0)).styleRank()).isNotNull();
		assertThat(remoteRatings.findStandings(artworks, List.of()).get(artworks.get(0)).styleRank()).isNull();

		List<Long> many = new ArrayList<>(artworks);
		java.util.stream.LongStream.rangeClosed(1, 600).forEach(offset -> many.add(Long.MAX_VALUE - offset));
		assertThat(remoteRatings.findStandings(many, List.of())).isEqualTo(localRatings.findStandings(artworks, List.of()));
	}

	@Test
	void promptUnlocksMatchTheLocalLookup() {
		assertThat(remoteUnlocks.unlocked(buyerId, artworks.get(0))).isTrue()
				.isEqualTo(localUnlocks.unlocked(buyerId, artworks.get(0)));
		assertThat(remoteUnlocks.unlocked(creatorId, artworks.get(0))).isFalse();
	}

	/** 입력이 틀려 원격이 400 이면 그 오류를 그대로 준다 — 옛 app 과 같은 응답이다(3b 마일스톤 🔴) */
	@Test
	void passesClientErrorsThroughUnchanged() {
		BusinessException local = catchBusiness(() -> localRatings.findRankEligible(null, List.of(), "abc", 5));
		BusinessException remote = catchBusiness(() -> remoteRatings.findRankEligible(null, List.of(), "abc", 5));
		assertThat(remote.errorCode()).isEqualTo(local.errorCode());
		assertThat(remote.getMessage()).isEqualTo(local.getMessage());
	}

	private static BusinessException catchBusiness(Runnable call) {
		try {
			call.run();
		} catch (BusinessException exception) {
			return exception;
		}
		throw new AssertionError("BusinessException expected");
	}

	/** 답을 못 받으면: 요약은 빈 값, 열람권은 안 산 것, 목록·판정은 503 */
	@Test
	void fallsBackPerScreenWhenEvaluationIsUnreachable() {
		EvaluationRemoteTestAccess wrongKey = client("http://127.0.0.1:" + port, "wrong");
		EvaluationRemoteTestAccess closed = client("http://127.0.0.1:1", KEY);
		// 경로가 없는 곳(배포·계약 어긋남)의 404 는 사용자 오류로 넘기지 않고 장애로 본다(3b 수정 검증 🟠)
		EvaluationRemoteTestAccess wrongPath = client("http://127.0.0.1:" + port + "/no-such-prefix", KEY);
		for (EvaluationRemoteTestAccess broken : List.of(wrongKey, closed, wrongPath)) {
			ArtworkRatingLookup ratings = broken.ratings();
			assertThat(ratings.findSummary(artworks.get(0))).isEmpty();
			assertThatThrownBy(() -> ratings.hasAnyMatch(artworks.get(0))).isInstanceOf(BusinessException.class)
					.hasFieldOrPropertyWithValue("errorCode",
							com.ssafy.aicc.common.error.CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
			assertThatThrownBy(() -> ratings.findRankEligible(null, List.of(), null, 5))
					.isInstanceOf(BusinessException.class);
			assertThatThrownBy(() -> ratings.findStandings(artworks, List.of()))
					.isInstanceOf(BusinessException.class);
			assertThat(broken.unlocks().unlocked(buyerId, artworks.get(0))).isFalse();
		}
	}

	private EvaluationRemoteTestAccess client(String baseUrl, String key) {
		return EvaluationRemoteTestAccess.connect(baseUrl, key, objectMapper);
	}

	private long artwork(String title, boolean hidden, long matches, long ratingMilli) {
		long id = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, hidden_at, image_object_key, image_content_type,
				    image_size_bytes, image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
				VALUES (:creatorId, :title, 'ACTIVE', 'UPLOADED', :hidden, CASE WHEN :hidden THEN now() END, :key,
				        'image/png', 1048576, 1024, 1024, :hash, now() + interval '15 minutes', now())
				RETURNING id
				""")
				.param("creatorId", creatorId).param("title", title).param("hidden", hidden)
				.param("key", "works/rt/" + UUID.randomUUID() + ".png")
				.param("hash", UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""))
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'USER')")
				.param("a", id).param("t", styleId).update();
		if (matches > 0) {
			long wins = matches * 3 / 5;
			jdbc.sql("""
					INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count, algorithm_version)
					VALUES (:id, :rating, :wins, :losses, :matches, 'elo-test')
					""").param("id", id).param("rating", ratingMilli).param("wins", wins).param("losses", matches - wins)
					.param("matches", matches).update();
		}
		return id;
	}
}
