package com.ssafy.aicc.studio.adapter;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.application.BaseImageKeyPort;

/**
 * {@link BaseImageKeyPort} 의 구현. 작품 표에서 저장 키를 꺼낸다.
 *
 * <p>JPA 를 쓰지 않는 이유는 {@code artworks} 가 studio 모듈 밖에 있기 때문이다
 * ({@code JdbcStudioCreationQuery} 와 같은 이유).
 *
 * <p><b>작성자를 같이 본다.</b> id 만으로 꺼내면 순차 id 를 찍어 남의 비공개 작품을
 * 기준 그림으로 삼을 수 있고, 그러면 그 구도가 새 그림에 그대로 남는다.
 *
 * <p><b>상태는 보지 않는다.</b> 방금 만들어 아직 분석 중({@code ANALYSIS_PENDING})인 그림을
 * 기준으로 삼는 것이 오히려 흔한 흐름이다 — 만들자마자 「이걸로 바꿔서 만들기」를 누른다.
 * 자기 그림이기만 하면 된다.
 */
@Component
class JdbcBaseImageKeyAdapter implements BaseImageKeyPort {

	private final JdbcClient jdbcClient;

	JdbcBaseImageKeyAdapter(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public Optional<String> objectKeyOf(String workId, long ownerId) {
		if (workId == null || workId.isBlank()) {
			return Optional.empty();
		}
		long id;
		try {
			id = Long.parseLong(workId.trim());
		} catch (NumberFormatException exception) {
			// 화면이 목 데이터의 `fake-1` 같은 값을 보낼 수 있다. 거절이 아니라 무시다 —
			// 기준 그림은 부속이고, 이것 때문에 생성을 막으면 사용자가 이유를 모른다.
			return Optional.empty();
		}
		return jdbcClient.sql("""
				SELECT image_object_key
				  FROM artworks
				 WHERE id = :id AND creator_id = :ownerId AND image_object_key IS NOT NULL
				""")
				.param("id", id)
				.param("ownerId", ownerId)
				.query(String.class)
				.optional();
	}
}
