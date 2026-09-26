package com.ssafy.aicc.artwork.admin;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.review.ReviewQueueQuery;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkOverview;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.CreatorWorks;

/**
 * 관리자 조회의 Artwork 몫(결정 #37 §3). 작품 수, 오늘 업로드·검수 대기, 화풍별 작품 수와 AI 분류 정확도를 센다. 레이팅·매치는
 * Evaluation 몫이다. 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 *
 * <p>작품은 <b>업로드가 끝난 것</b>만 센다. 자리만 잡고 올리다 만 행을 세면 실제보다 부풀려진다.
 */
@Component
public class ArtworkAdminStatsQuery {

	private static final String UPLOADED = "status NOT IN ('UPLOAD_PENDING', 'UPLOAD_EXPIRED')";

	/**
	 * 작품의 <b>확정</b> 화풍. AI 태그가 적용되기 전에는 {@code artwork_tags} 에 사용자가 고른 것만 달려 있고 그마저 없을 수
	 * 있다. {@code JdbcReviewQueueQuery} 가 같은 이유로 같은 식을 쓴다.
	 */
	private static final String FINAL_STYLE = "COALESCE(primary_style.tag_id, artwork.declared_style_tag_id)";

	/**
	 * 화풍 한 줄. <b>정확도는 「AI 가 1순위로 제안한 화풍 == 확정 화풍」의 비율이다.</b> 최신 분석(revision 이 가장 큰 잡)의
	 * confidence 최고값 하나만 본다.
	 */
	private static final String STYLES = """
			SELECT style.id, style.display_name, style.active,
			       COALESCE(stat.works, 0) AS works, COALESCE(stat.ai_total, 0) AS ai_total, COALESCE(stat.ai_hit, 0) AS ai_hit
			  FROM tags style
			  LEFT JOIN LATERAL (
			      SELECT count(*) AS works,
			             count(*) FILTER (WHERE ai.tag_id IS NOT NULL) AS ai_total,
			             count(*) FILTER (WHERE ai.tag_id = %1$s) AS ai_hit
			        FROM artworks artwork
			        LEFT JOIN artwork_tags primary_style
			               ON primary_style.artwork_id = artwork.id AND primary_style.primary_style = true
			        LEFT JOIN LATERAL (
			            SELECT job_tag.tag_id
			              FROM ai_analysis_jobs job
			              JOIN ai_analysis_job_tags job_tag ON job_tag.analysis_job_id = job.id AND job_tag.axis = 'STYLE'
			             WHERE job.artwork_id = artwork.id
			             ORDER BY job.revision DESC, job_tag.confidence DESC
			             LIMIT 1
			        ) ai ON true
			       WHERE %1$s = style.id AND artwork.%2$s
			  ) stat ON true
			 WHERE style.category = 'STYLE'
			""".formatted(FINAL_STYLE, UPLOADED);

	private static final RowMapper<ArtworkStyleStat> STYLE = (rs, row) -> new ArtworkStyleStat(rs.getLong("id"),
			rs.getString("display_name"), rs.getBoolean("active"), rs.getLong("works"), rs.getLong("ai_total"),
			rs.getLong("ai_hit"));

	private final JdbcClient jdbc;
	private final ReviewQueueQuery reviewQueue;

	ArtworkAdminStatsQuery(JdbcClient jdbc, ReviewQueueQuery reviewQueue) {
		this.jdbc = jdbc;
		this.reviewQueue = reviewQueue;
	}

	/** 사람마다 업로드를 마친 작품 수. 작품이 없는 사람은 결과에 없다 */
	public List<CreatorWorks> works(Collection<Long> userIds) {
		if (userIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("SELECT creator_id, count(*) AS works FROM artworks WHERE creator_id IN (:ids) AND "
						+ UPLOADED + " GROUP BY creator_id")
				.param("ids", userIds)
				.query((rs, row) -> new CreatorWorks(rs.getLong("creator_id"), rs.getLong("works")))
				.list();
	}

	/** 오늘 업로드와 검수 대기. 이의신청은 표가 없어 0 이다 */
	public ArtworkOverview overview(Instant since) {
		long uploads = jdbc.sql("SELECT count(*) FROM artworks WHERE created_at >= :since AND " + UPLOADED)
				.param("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC))
				.query(Long.class).single();
		ReviewQueueQuery.Counts counts = reviewQueue.counts();
		return new ArtworkOverview(uploads, counts.pending(), counts.appeal());
	}

	/** 화풍 목록 순서({@code sort_order}) 그대로다 */
	public List<ArtworkStyleStat> styles() {
		return jdbc.sql(STYLES + " ORDER BY style.sort_order, style.id").query(STYLE).list();
	}

	public List<ArtworkStyleStat> style(long styleId) {
		return jdbc.sql(STYLES + " AND style.id = :styleId").param("styleId", styleId).query(STYLE).list();
	}
}
