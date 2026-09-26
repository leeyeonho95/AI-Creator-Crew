package com.ssafy.aicc.report.adapter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.ReportFragments;
import com.ssafy.aicc.common.composition.ReportFragments.ReportMatch;
import com.ssafy.aicc.common.composition.ReportFragments.ReportRating;
import com.ssafy.aicc.common.composition.ReportFragments.ReportWork;
import com.ssafy.aicc.report.service.WorkReportQuery;

/**
 * 작품 성적 리포트를 조각에서 조립한다(결정 #37 §6). 작품의 주인·상태·썸네일·해시태그는 Artwork, 레이팅과 경기 기록은
 * Evaluation, 상대 창작자의 handle·닉네임은 app 의 사용자 읽기 모델({@code user_profiles}, app 소유)이 준다.
 *
 * <p>상대 작품이나 상대 창작자를 찾지 못한 경기는 뺀다 — 옛 SQL 이 두 표를 안쪽 조인으로 붙였던 것과 같다. 조각 하나라도
 * 응답하지 않으면 503 이다(경기 수·강약·구간이 서로 얽혀 있다).
 */
@Component
class ComposedWorkReportQuery implements WorkReportQuery {

	private final ReportSources sources;
	private final JdbcClient jdbc;

	ComposedWorkReportQuery(ReportSources sources, JdbcClient jdbc) {
		this.sources = sources;
		this.jdbc = jdbc;
	}

	@Override
	public Optional<Report> load(long artworkId, long ownerId) {
		Optional<ReportWork> mine = sources.works(List.of(artworkId)).stream().findFirst();
		if (mine.isEmpty() || mine.get().creatorId() != ownerId || !"ACTIVE".equals(mine.get().status())
				|| mine.get().styleId() == null) {
			return Optional.empty();
		}
		ReportRating rating = sources.rating(artworkId);
		Map<Long, ReportWork> opponents = opponents(rating.matches());
		Map<Long, String[]> creators = creators(opponents.values());

		List<Match> matches = new ArrayList<>();
		Map<Long, Set<String>> hashtags = new HashMap<>();
		for (ReportMatch match : rating.matches()) {
			ReportWork opponent = opponents.get(match.oppArtworkId());
			String[] creator = opponent == null ? null : creators.get(opponent.creatorId());
			if (creator == null) {
				continue;
			}
			matches.add(new Match(match.voteId(), match.at().toInstant(), match.won(), match.myRatingBefore(),
					match.myRatingAfter(), opponent.artworkId(), opponent.objectKey(), opponent.hidden(), creator[0],
					creator[1], match.oppRatingBefore()));
			if (!opponent.hashtags().isEmpty()) {
				hashtags.put(opponent.artworkId(), new HashSet<>(opponent.hashtags()));
			}
		}
		ReportWork work = mine.get();
		Head head = new Head(work.artworkId(), work.objectKey(), work.styleId(), rating.ratingMilli(), rating.wins(),
				rating.losses(), rating.matchCount());
		return Optional.of(new Report(head, matches, hashtags));
	}

	/** 상대 작품들. 한 번에 묻는 수에 상한이 있어 나눠 묻는다 */
	private Map<Long, ReportWork> opponents(List<ReportMatch> matches) {
		List<Long> ids = matches.stream().map(ReportMatch::oppArtworkId).distinct().toList();
		Map<Long, ReportWork> found = new HashMap<>();
		for (int from = 0; from < ids.size(); from += ReportFragments.MAX_WORKS) {
			sources.works(ids.subList(from, Math.min(ids.size(), from + ReportFragments.MAX_WORKS)))
					.forEach(work -> found.put(work.artworkId(), work));
		}
		return found;
	}

	/** 상대 창작자의 handle·닉네임 — app 소유 사용자 읽기 모델 */
	private Map<Long, String[]> creators(java.util.Collection<ReportWork> works) {
		List<Long> ids = works.stream().map(ReportWork::creatorId).distinct().toList();
		Map<Long, String[]> found = new HashMap<>();
		if (ids.isEmpty()) {
			return found;
		}
		jdbc.sql("SELECT user_id, handle, nickname FROM user_profiles WHERE user_id IN (:ids)")
				.param("ids", ids)
				.query((rs, row) -> found.put(rs.getLong("user_id"),
						new String[] {rs.getString("handle"), rs.getString("nickname")}))
				.list();
		return found;
	}
}
