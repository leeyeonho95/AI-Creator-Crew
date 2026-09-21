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
			   AND artwork.status = 'ACTIVE'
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
