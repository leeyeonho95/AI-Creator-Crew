package com.ssafy.aicc.artwork.generated;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Studio 「오늘 만든 것」 목록이 거를 작품 상태(MSA 5단계). 같은 프로세스의 app 이 부르고, studio-service 는 같은 값을
 * {@code POST /internal/v1/artworks/summaries:batch-get} 으로 받는다.
 *
 * <p>없는 번호는 결과에 없다 — 부른 쪽은 그 생성물을 목록에서 뺀다.
 */
@Service
public class GeneratedArtworkStates {

	private final JdbcClient jdbc;

	GeneratedArtworkStates(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Map<Long, State> find(Collection<Long> artworkIds) {
		Map<Long, State> states = new LinkedHashMap<>();
		if (artworkIds.isEmpty()) {
			return states;
		}
		jdbc.sql("SELECT id, status, hidden FROM artworks WHERE id IN (:ids)")
				.param("ids", artworkIds)
				.query((row, index) -> states.put(row.getLong("id"),
						new State(row.getString("status"), row.getBoolean("hidden"))))
				.list();
		return states;
	}

	public record State(String status, boolean hidden) {
	}
}
