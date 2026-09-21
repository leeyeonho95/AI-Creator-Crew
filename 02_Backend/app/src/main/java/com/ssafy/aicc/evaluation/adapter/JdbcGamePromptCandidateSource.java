package com.ssafy.aicc.evaluation.adapter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.game.GamePromptCandidate;
import com.ssafy.aicc.evaluation.game.GamePromptCandidateSource;

/**
 * 프롬프트 게임 후보.
 *
 * <p><b>`PUBLIC` 인 프롬프트만 온다.</b> 비공개는 물론이고 판매용(`FOR_SALE`)도 뺀다 — 돈 받고
 * 파는 글을 게임 지문으로 공짜로 보여주면 파는 사람이 다시는 안 올린다.
 *
 * <p>태그는 한 작품에 여러 줄이라 join 하면 작품이 중복된다. 한 번에 읽고 여기서 묶는다 —
 * 후보가 많아야 수백 건이라 따로 질의하는 것보다 싸다.
 */
@Component
public class JdbcGamePromptCandidateSource implements GamePromptCandidateSource {

	private static final String SQL = """
			SELECT a.id,
			       primary_style.tag_id AS style_tag_id,
			       g.prompt,
			       t.display_name AS tag_name
			FROM artworks a
			JOIN artwork_tags primary_style
			  ON primary_style.artwork_id = a.id
			 AND primary_style.primary_style = true
			JOIN artwork_generation_metadata g ON g.artwork_id = a.id
			LEFT JOIN artwork_tags hashtag
			  ON hashtag.artwork_id = a.id
			 AND hashtag.primary_style = false
			LEFT JOIN tags t ON t.id = hashtag.tag_id AND t.category = 'HASHTAG'
			WHERE a.status = 'ACTIVE'
			  AND a.hidden = false
			  AND a.creator_id <> :excludedCreatorId
			  AND g.prompt_visibility = 'PUBLIC'
			  AND btrim(COALESCE(g.prompt, '')) <> ''
			ORDER BY a.id, t.display_name
			""";

	private final JdbcClient jdbcClient;

	public JdbcGamePromptCandidateSource(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<GamePromptCandidate> candidates(long excludedCreatorId) {
		Map<Long, Row> rows = new LinkedHashMap<>();
		jdbcClient.sql(SQL)
				.param("excludedCreatorId", excludedCreatorId)
				.query((rs, rowNum) -> {
					long artworkId = rs.getLong("id");
					Row row = rows.computeIfAbsent(
							artworkId,
							id -> new Row(id, rs2StyleTagId(rs), rs2Prompt(rs), new ArrayList<>()));
					String tag = rs.getString("tag_name");
					if (tag != null && !row.tags().contains(tag)) {
						row.tags().add(tag);
					}
					return artworkId;
				})
				.list();

		return rows.values().stream()
				.map(r -> new GamePromptCandidate(r.artworkId(), r.styleTagId(), r.prompt(), r.tags()))
				.toList();
	}

	private static long rs2StyleTagId(java.sql.ResultSet rs) {
		try {
			return rs.getLong("style_tag_id");
		} catch (java.sql.SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String rs2Prompt(java.sql.ResultSet rs) {
		try {
			return rs.getString("prompt");
		} catch (java.sql.SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private record Row(long artworkId, long styleTagId, String prompt, List<String> tags) {
	}
}
