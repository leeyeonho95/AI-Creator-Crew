package com.ssafy.aicc.studio.adapter;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.application.StudioCreationQuery;

/**
 * 내 생성 목록을 한 번의 질의로 읽는다.
 *
 * <p>JPA 를 쓰지 않는 이유는 {@code artworks.hidden} 이 스튜디오 모듈 밖에 있기 때문이다.
 * 출품 여부가 작품 쪽 상태라 스튜디오 엔티티만으로는 조인할 수 없다.
 * {@code JdbcMyArtworkQuery} 가 같은 이유로 같은 모양을 쓴다.
 */
@Component
class JdbcStudioCreationQuery implements StudioCreationQuery {

	/**
	 * <b>{@code artworks} 를 INNER JOIN 한다.</b> 잡의 {@code artwork_id} 는
	 * {@code ON DELETE SET NULL} 이라 작품이 지워지면 null 이 된다. 그 행을 내보내면
	 * {@code workId} 가 null 이 되어 화면의 zod 파싱이 <b>목록 전체를</b> 버린다
	 * ({@code workId: z.string()}). 한 점 때문에 나머지를 못 보는 것이 제일 나쁘다.
	 *
	 * <p>{@code status = 'SUCCEEDED'} 만 본다. 실패·만료 잡에는 보여 줄 그림이 없다.
	 * 철회된 작품({@code WITHDRAWN})도 뺀다 — 목록에서 눌렀을 때 열리지 않는다.
	 *
	 * <p><b>{@code ANALYSIS_PENDING} 도 넣는다.</b> 전에는 {@code ACTIVE} 만 봤는데,
	 * 생성 직후의 작품은 {@code ANALYSIS_PENDING} 으로 만들어지고 AI 분석이 끝나야
	 * {@code ACTIVE} 가 된다. 그 사이가 <b>수십 초</b>다 —
	 * 2026-09-23 실측: 작품 생성 10:27:53 → 분석 시작 10:28:17 → {@code ACTIVE} 10:28:19.
	 *
	 * <p>그런데 화면은 그림이 나오자마자 「올리기」를 눌러 {@code /upload?work=N} 으로
	 * 간다. 그 15초 뒤에 부른 이 질의가 방금 만든 그림을 빼고 돌려주는 바람에
	 * <b>「스튜디오에서 넘어온 그림을 찾지 못했습니다」</b>가 떴다. 실제로 그렇게 막혔다
	 * (작품 589, 조회 10:28:04).
	 *
	 * <p><b>분석을 기다리게 하지 않는다</b>는 것이 이 흐름의 결정이다 —
	 * {@code StudioSubmitController} 도 {@code StudioWorkClassificationController} 도
	 * 분석 전에 부를 수 있게 돼 있는데 목록만 아니었다. 유해 판정으로 내려간 것
	 * ({@code REJECTED}·{@code REVIEW_NEEDED})은 그대로 뺀다.
	 */
	private static final String SQL = """
			SELECT job.artwork_id    AS artwork_id,
			       job.output_key    AS output_key,
			       job.width         AS width,
			       job.height        AS height,
			       job.prompt        AS prompt,
			       model.display_name AS model_name,
			       job.created_at    AS created_at,
			       artwork.hidden    AS hidden
			  FROM studio_generate_jobs job
			  JOIN studio_models model ON model.id = job.model_id
			  JOIN artworks artwork    ON artwork.id = job.artwork_id
			 WHERE job.user_id = :userId
			   AND job.created_at >= :from
			   AND job.status = 'SUCCEEDED'
			   AND artwork.status IN ('ACTIVE', 'ANALYSIS_PENDING')
			 ORDER BY job.created_at DESC
			 LIMIT :limit
			""";

	private final JdbcClient jdbcClient;

	JdbcStudioCreationQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<StudioCreationRow> findMine(long userId, Instant from, int limit) {
		return jdbcClient.sql(SQL)
				.param("userId", userId)
				// created_at 이 timestamptz 라 Instant 를 그대로 넘긴다. KST 자정 계산은 서비스의 몫이고
				// 여기는 어느 오프셋으로 받든 같은 순간을 가리킨다.
				.param("from", OffsetDateTime.ofInstant(from, ZoneOffset.UTC))
				.param("limit", limit)
				.query((resultSet, rowNumber) -> new StudioCreationRow(
						resultSet.getLong("artwork_id"),
						resultSet.getString("output_key"),
						// 워커가 치수를 안 준 잡이 있을 수 있다. getInt 는 null 을 0 으로 뭉개므로
						// getObject 로 받아 "모른다"와 "0"을 구분한 채 올려 보낸다.
						resultSet.getObject("width", Integer.class),
						resultSet.getObject("height", Integer.class),
						resultSet.getString("prompt"),
						resultSet.getString("model_name"),
						createdAt(resultSet.getObject("created_at", OffsetDateTime.class)),
						resultSet.getBoolean("hidden")))
				.list();
	}

	private static Instant createdAt(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}
}
