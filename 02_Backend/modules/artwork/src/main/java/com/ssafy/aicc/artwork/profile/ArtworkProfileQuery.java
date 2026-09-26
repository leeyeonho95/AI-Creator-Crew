package com.ssafy.aicc.artwork.profile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.ProfileFragments.ArtworkProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.StyleName;
import com.ssafy.aicc.common.composition.ProfileFragments.Work;

/**
 * 프로필의 Artwork 몫(결정 #37 §5). 작품의 지금 상태(공개·숨김·제목)는 Artwork 표가 정본이라 여기서 읽는다 — 읽기 모델의 지연
 * 없이 숨김·제목 변경이 곧바로 반영된다. 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 */
@Component
public class ArtworkProfileQuery {

	/** 공개 작품: 활동 중이고 숨기지 않았고 대표 화풍이 있다 */
	private static final String PUBLIC_WORK = """
			SELECT artwork.id AS artwork_id, artwork.title,
			       COALESCE(artwork.image_thumb_object_key, artwork.image_object_key) AS object_key,
			       primary_style.tag_id AS style_id
			  FROM artworks artwork
			  JOIN artwork_tags primary_style
			    ON primary_style.artwork_id = artwork.id AND primary_style.primary_style = true
			 WHERE artwork.status = 'ACTIVE' AND artwork.hidden = false
			""";

	private static final RowMapper<Work> WORK = (rs, row) -> new Work(rs.getLong("artwork_id"), rs.getString("title"),
			rs.getString("object_key"), rs.getLong("style_id"));

	private final JdbcClient jdbc;

	ArtworkProfileQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * @param recent 최신 공개 작품 수. 0 이면 싣지 않는다
	 * @param picked 지금 공개인지 확인할 작품 번호(대표작 후보). 요청 순서를 지킨다
	 */
	public ArtworkProfile find(long userId, int recent, Collection<Long> picked) {
		long works = jdbc.sql("SELECT count(*) FROM artworks WHERE creator_id = :userId AND status = 'ACTIVE'")
				.param("userId", userId).query(Long.class).single();
		List<Work> recentWorks = recent <= 0 ? List.of() : jdbc.sql(PUBLIC_WORK
						+ " AND artwork.creator_id = :userId ORDER BY artwork.created_at DESC, artwork.id DESC LIMIT :limit")
				.param("userId", userId).param("limit", recent).query(WORK).list();
		List<Work> pickedWorks = new ArrayList<>();
		if (!picked.isEmpty()) {
			Map<Long, Work> found = new HashMap<>();
			jdbc.sql(PUBLIC_WORK + " AND artwork.creator_id = :userId AND artwork.id IN (:ids)")
					.param("userId", userId).param("ids", picked).query(WORK).list()
					.forEach(work -> found.put(work.artworkId(), work));
			picked.stream().map(found::get).filter(work -> work != null).forEach(pickedWorks::add);
		}
		List<StyleName> styles = jdbc.sql("SELECT id, display_name FROM tags WHERE category = 'STYLE' ORDER BY id")
				.query((rs, row) -> new StyleName(rs.getLong("id"), rs.getString("display_name"))).list();
		return new ArtworkProfile(works, recentWorks, pickedWorks, styles);
	}
}
