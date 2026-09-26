package com.ssafy.aicc.artwork.report;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.ReportFragments.ReportWork;

/**
 * 작품 성적 리포트의 Artwork 몫(결정 #37 §6) — 리포트 대상 작품과 상대 작품들의 지금 상태·대표 화풍·해시태그. 내부 API 와 같은
 * 프로세스 조립(app 단독)이 같이 쓴다.
 */
@Component
public class ArtworkReportQuery {

	private final JdbcClient jdbc;

	ArtworkReportQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 없는 번호는 빠진다 */
	public List<ReportWork> find(Collection<Long> artworkIds) {
		if (artworkIds.isEmpty()) {
			return List.of();
		}
		Map<Long, List<String>> hashtags = new HashMap<>();
		jdbc.sql("""
						SELECT at.artwork_id, t.display_name
						  FROM artwork_tags at
						  JOIN tags t ON t.id = at.tag_id
						 WHERE at.artwork_id IN (:ids) AND t.category = 'HASHTAG'
						""")
				.param("ids", artworkIds)
				.query((rs, row) -> {
					hashtags.computeIfAbsent(rs.getLong("artwork_id"), id -> new ArrayList<>()).add(rs.getString("display_name"));
					return null;
				})
				.list();
		return jdbc.sql("""
						SELECT a.id, a.creator_id, a.status, a.hidden,
						       COALESCE(a.image_thumb_object_key, a.image_object_key) AS object_key,
						       (SELECT s.tag_id FROM artwork_tags s
						         WHERE s.artwork_id = a.id AND s.primary_style = true LIMIT 1) AS style_id
						  FROM artworks a
						 WHERE a.id IN (:ids)
						""")
				.param("ids", artworkIds)
				.query((rs, row) -> new ReportWork(rs.getLong("id"), rs.getLong("creator_id"), rs.getString("status"),
						rs.getBoolean("hidden"), rs.getString("object_key"), rs.getObject("style_id", Long.class),
						hashtags.getOrDefault(rs.getLong("id"), List.of())))
				.list();
	}
}
