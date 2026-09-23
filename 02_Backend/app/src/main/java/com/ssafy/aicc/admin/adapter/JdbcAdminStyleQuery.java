package com.ssafy.aicc.admin.adapter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.service.AdminStyleQuery;

@Component
class JdbcAdminStyleQuery implements AdminStyleQuery {

	/**
	 * 작품의 <b>확정</b> 화풍.
	 *
	 * <p>AI 태그가 적용되기 전에는 {@code artwork_tags} 에 사용자가 고른 것만 달려 있고 그마저
	 * 없을 수 있다. {@code JdbcReviewQueueQuery} 가 같은 이유로 같은 식을 쓴다.
	 */
	private static final String FINAL_STYLE =
			"COALESCE(primary_style.tag_id, artwork.declared_style_tag_id)";

	/**
	 * 화풍 한 줄의 운영 지표.
	 *
	 * <p><b>정확도는 「AI 가 1순위로 제안한 화풍 == 확정 화풍」의 비율이다.</b> 확정된 화풍을
	 * 기준으로 센다 - 「이 화풍으로 분류된 작품 중 AI 가 맞힌 비율」이 화면이 묻는 것이다.
	 * 최신 분석(revision 이 가장 큰 잡)의 confidence 최고값 하나만 본다.
	 *
	 * <p>업로드가 끝나지 않은 작품은 제외한다. 아직 그림이 없는 행이라 분류를 말할 수 없다.
	 */
	private static final String SQL = """
			SELECT style.id,
				style.display_name,
				style.active,
				COALESCE(stat.works, 0) AS works,
				COALESCE(stat.avg_rating_milli, 0) AS avg_rating_milli,
				COALESCE(stat.ai_total, 0) AS ai_total,
				COALESCE(stat.ai_hit, 0) AS ai_hit,
				(SELECT count(*) FROM votes vote WHERE vote.style_tag_id = style.id) AS matches
			FROM tags style
			LEFT JOIN LATERAL (
				SELECT count(*) AS works,
					avg(rating.rating_milli) AS avg_rating_milli,
					count(*) FILTER (WHERE ai.tag_id IS NOT NULL) AS ai_total,
					count(*) FILTER (WHERE ai.tag_id = %s) AS ai_hit
				FROM artworks artwork
				LEFT JOIN artwork_tags primary_style
					   ON primary_style.artwork_id = artwork.id
					  AND primary_style.primary_style = true
				LEFT JOIN artwork_ratings rating ON rating.artwork_id = artwork.id
				LEFT JOIN LATERAL (
					SELECT job_tag.tag_id
					FROM ai_analysis_jobs job
					JOIN ai_analysis_job_tags job_tag
					  ON job_tag.analysis_job_id = job.id
					 AND job_tag.axis = 'STYLE'
					WHERE job.artwork_id = artwork.id
					ORDER BY job.revision DESC, job_tag.confidence DESC
					LIMIT 1
				) ai ON true
				WHERE %s = style.id
				AND artwork.status NOT IN ('UPLOAD_PENDING', 'UPLOAD_EXPIRED')
			) stat ON true
			WHERE style.category = 'STYLE'
			""".formatted(FINAL_STYLE, FINAL_STYLE);

	private static final String ORDER = "ORDER BY style.sort_order, style.id\n";

	private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(
			rs.getLong("id"),
			rs.getString("display_name"),
			rs.getLong("works"),
			rs.getLong("matches"),
			points(rs.getBigDecimal("avg_rating_milli")),
			accuracy(rs.getLong("ai_total"), rs.getLong("ai_hit")),
			0L,
			rs.getBoolean("active"));

	private final JdbcClient jdbcClient;

	JdbcAdminStyleQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<Row> findAll() {
		return jdbcClient.sql(SQL + ORDER).query(MAPPER).list();
	}

	@Override
	public Optional<Row> findOne(long styleId) {
		return jdbcClient.sql(SQL + "AND style.id = :styleId\n")
				.param("styleId", styleId)
				.query(MAPPER)
				.optional();
	}

	/** 1/1000 단위 저장값을 점수로 절단한다. 랭킹 화면이 쓰는 규칙과 같다. */
	private static long points(BigDecimal milli) {
		return milli == null ? 0L : milli.divide(BigDecimal.valueOf(1000), 0, RoundingMode.DOWN).longValue();
	}

	/** 분석 결과가 하나도 없으면 null 이다. 0 은 「전부 틀렸다」는 뜻이라 쓸 수 없다. */
	private static Double accuracy(long total, long hit) {
		return total == 0 ? null : BigDecimal.valueOf(hit)
				.divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
				.doubleValue();
	}
}
