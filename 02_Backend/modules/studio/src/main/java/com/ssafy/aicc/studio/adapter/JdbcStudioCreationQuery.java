package com.ssafy.aicc.studio.adapter;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.application.StudioCreationQuery;

/**
 * 내 생성 목록을 Studio 표에서만 읽는다(MSA 5단계). 전에는 {@code artworks} 를 JOIN 해 숨김·상태를 같이 읽었는데,
 * 작품 표는 Artwork 소유라 이제 작품 상태는 {@code GeneratedArtworkStatePort} 로 따로 묻는다.
 *
 * <p>{@code status = 'SUCCEEDED'} 만 본다. 실패·만료 잡과 등록을 기다리는 잡에는 보여 줄 작품이 없다.
 * {@code artwork_id} 가 없는 옛 행(작품이 지워져 FK 가 비운 것)도 뺀다 — 그 행을 내보내면 {@code workId} 가 null 이
 * 되어 화면의 zod 파싱이 <b>목록 전체를</b> 버린다.
 */
@Component
class JdbcStudioCreationQuery implements StudioCreationQuery {

	private static final String SQL = """
			SELECT job.artwork_id    AS artwork_id,
			       job.output_key    AS output_key,
			       job.width         AS width,
			       job.height        AS height,
			       job.prompt        AS prompt,
			       model.display_name AS model_name,
			       job.created_at    AS created_at
			  FROM studio_generate_jobs job
			  JOIN studio_models model ON model.id = job.model_id
			 WHERE job.user_id = :userId
			   AND job.created_at >= :from
			   AND job.status = 'SUCCEEDED'
			   AND job.artwork_id IS NOT NULL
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
						createdAt(resultSet.getObject("created_at", OffsetDateTime.class))))
				.list();
	}

	private static Instant createdAt(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}
}
