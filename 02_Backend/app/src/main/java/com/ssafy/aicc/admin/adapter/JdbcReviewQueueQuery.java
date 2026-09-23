package com.ssafy.aicc.admin.adapter;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.domain.RejectReason;
import com.ssafy.aicc.admin.service.ReviewQueueQuery;

@Component
class JdbcReviewQueueQuery implements ReviewQueueQuery {

	private static final String SELECT = """
			SELECT artwork.id,
			       -- 검수는 그림을 보고 판단한다. 격자용 썸네일로는 못 가린다
			       COALESCE(artwork.image_medium_object_key, artwork.image_object_key)
			           AS image_object_key,
			       artwork.image_width,
			       artwork.image_height,
			       artwork.creator_id,
			       creator.nickname,
			       -- V17 이 백필했지만 null 인 행이 남아 있어도 화면이 비지 않게 한다.
			       -- 규칙의 정본은 User.defaultHandle 이다 - 바꾸려면 양쪽을 같이 본다.
			       COALESCE(creator.handle, 'u' || creator.user_id) AS creator_handle,
			       COALESCE(primary_style.tag_id, artwork.declared_style_tag_id) AS style_id,
			       artwork.origin,
			       (latest_job.response_payload -> 'moderation' -> 'scores' ->> 'sexual')::numeric
			           AS score_sexual,
			       (latest_job.response_payload -> 'moderation' -> 'scores' ->> 'violence')::numeric
			           AS score_violence,
			       (latest_job.response_payload -> 'moderation' -> 'scores' ->> 'hate')::numeric
			           AS score_hate,
			       (SELECT count(*)
			          FROM artwork_review_decisions prior
			          JOIN artworks prior_work ON prior_work.id = prior.artwork_id
			         WHERE prior_work.creator_id = artwork.creator_id
			           AND prior.approved = false
			           AND prior.artwork_id <> artwork.id) AS prior_rejections,
			       artwork.upload_completed_at,
			       decision.approved AS decision_approved,
			       decision.reason   AS decision_reason,
			       decision.note     AS decision_note,
			       decision.decided_at
			""";

	/**
	 * 대표 화풍은 {@code LEFT JOIN} 이다.
	 *
	 * <p>검수 대기 작품은 AI 태그가 아직 {@code artwork_tags} 에 적용되지 않았고
	 * ({@code AiAnalysisResultService} 가 ACTIVE 일 때만 옮긴다) 사용자가 1단계에서 고른
	 * {@code TagSource.USER} 화풍만 달려 있다. 그것마저 없을 수 있으므로 끊지 않고
	 * {@code declared_style_tag_id} 로 떨어뜨린다 — 화풍 하나 없다고 검수 목록에서
	 * 작품이 사라지면 그게 더 나쁘다.
	 *
	 * <p>moderation 점수는 잡의 {@code response_payload} 에서 꺼낸다. 컬럼으로 두지 않은
	 * 값이고, 화면은 판단 근거로만 쓴다.
	 */
	private static final String FROM = """
			FROM artworks artwork
			JOIN user_profiles creator ON creator.user_id = artwork.creator_id
			LEFT JOIN artwork_tags primary_style
			       ON primary_style.artwork_id = artwork.id
			      AND primary_style.primary_style = true
			LEFT JOIN artwork_review_decisions decision ON decision.artwork_id = artwork.id
			LEFT JOIN LATERAL (
			    SELECT job.response_payload
			      FROM ai_analysis_jobs job
			     WHERE job.artwork_id = artwork.id
			     ORDER BY job.revision DESC
			     LIMIT 1
			) latest_job ON true
			""";

	private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(
			rs.getLong("id"),
			rs.getString("image_object_key"),
			rs.getInt("image_width"),
			rs.getInt("image_height"),
			rs.getLong("creator_id"),
			rs.getString("nickname"),
			rs.getString("creator_handle"),
			rs.getObject("style_id") == null ? null : rs.getLong("style_id"),
			rs.getString("origin"),
			rs.getBigDecimal("score_sexual"),
			rs.getBigDecimal("score_violence"),
			rs.getBigDecimal("score_hate"),
			rs.getLong("prior_rejections"),
			rs.getObject("upload_completed_at", OffsetDateTime.class),
			rs.getObject("decision_approved") == null ? null : rs.getBoolean("decision_approved"),
			rs.getString("decision_reason") == null
					? null : RejectReason.valueOf(rs.getString("decision_reason")),
			rs.getString("decision_note"),
			rs.getObject("decided_at", OffsetDateTime.class));

	private final JdbcClient jdbcClient;

	JdbcReviewQueueQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<Row> find(Tab tab, int limit) {
		if (tab == Tab.APPEAL) {
			// 이의신청 표가 없다. 빈 목록이 사실이다 - 0 건인 것과 기능이 없는 것을
			// 화면에서 구별할 수는 없지만, 없는 값을 지어내는 것보다는 낫다.
			return List.of();
		}
		return jdbcClient.sql(SELECT + FROM + condition(tab) + """
				ORDER BY %s
				LIMIT :limit
				""".formatted(order(tab)))
				.param("limit", limit)
				.query(MAPPER)
				.list();
	}

	@Override
	public Optional<Row> findOne(long artworkId) {
		return jdbcClient.sql(SELECT + FROM + "WHERE artwork.id = :artworkId\n")
				.param("artworkId", artworkId)
				.query(MAPPER)
				.optional();
	}

	@Override
	public Counts counts() {
		long pending = jdbcClient.sql("SELECT count(*) FROM artworks WHERE status = 'REVIEW_NEEDED'")
				.query(Long.class)
				.single();
		long done = jdbcClient.sql("SELECT count(*) FROM artwork_review_decisions")
				.query(Long.class)
				.single();
		return new Counts(pending, 0L, done);
	}

	private static String condition(Tab tab) {
		return tab == Tab.DONE
				? "WHERE decision.artwork_id IS NOT NULL\n"
				: "WHERE artwork.status = 'REVIEW_NEEDED'\n";
	}

	/**
	 * 대기는 <b>오래된 것부터</b>다. 기다린 순서대로 처리해야 오래된 작품이 뒤로 밀리지 않는다.
	 * 처리함은 최근 판단이 위에 와야 방금 무엇을 했는지 보인다.
	 */
	private static String order(Tab tab) {
		return tab == Tab.DONE
				? "decision.decided_at DESC, artwork.id DESC"
				: "artwork.upload_completed_at ASC, artwork.id ASC";
	}
}
