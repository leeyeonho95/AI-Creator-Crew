package com.ssafy.aicc.identity.profile;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.ProfileFragments.ArtworkProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.EvaluationProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.ProfileCard;
import com.ssafy.aicc.common.composition.ProfileFragments.RatedWork;
import com.ssafy.aicc.common.composition.ProfileFragments.StyleName;
import com.ssafy.aicc.identity.service.MyProfileQuery;
import com.ssafy.aicc.mentoring.service.MentorSettingsStore;

/**
 * 내 프로필·공개 프로필을 조각에서 조립한다(결정 #37 §5). 사람은 Identity, 작품 수·최근 작품·화풍 이름·대표작의 지금 상태는
 * Artwork, 비교 수·경기 수·화풍별 성적·대표작 순서는 Evaluation, 멘토링 횟수·멘토 단가는 app(멘토링)이 준다. app 은 다른 서비스
 * 표를 SQL 로 읽지 않는다.
 *
 * <p>대표작은 Evaluation 이 레이팅 순으로 준 번호를 Artwork 가 지금 공개인지 다시 걸러 준다 — 숨김·제목 변경이 읽기 모델 지연
 * 없이 곧바로 반영된다. 걸러져 모자랄 수 있어 후보를 두 배로 받는다.
 *
 * <p>조각 하나라도 응답하지 않으면 503 이다. 프로필은 숫자가 서로 얽혀 있어(한 줄 요약이 성적·경기 수·작품 수를 같이 쓴다)
 * 일부만 보여 주면 틀린 문장이 된다.
 */
@Component
class ComposedMyProfileQuery implements MyProfileQuery {

	private final ProfileSources sources;
	private final MentorSettingsStore mentorSettings;
	private final JdbcClient jdbc;

	ComposedMyProfileQuery(ProfileSources sources, MentorSettingsStore mentorSettings, JdbcClient jdbc) {
		this.sources = sources;
		this.mentorSettings = mentorSettings;
		this.jdbc = jdbc;
	}

	@Override
	public Profile load(long userId, int recentWorks, int bestWorks, boolean publicOnly) {
		Optional<ProfileCard> found = sources.card(userId);
		if (found.isEmpty()) {
			return new Profile(null, null, List.of(), List.of(), List.of(), 0);
		}
		ProfileCard card = found.get();
		if (publicOnly && !card.publicProfile()) {
			// 비공개면 여기서 끝낸다. 부른 쪽이 카드를 보고 404 로 답한다
			return new Profile(new Card(card.handle(), card.nickname(), card.profileImage(), false, card.mentor(), null,
					card.joinedAt().toInstant()), null, List.of(), List.of(), List.of(), 0);
		}
		EvaluationProfile evaluation = sources.evaluation(userId, bestWorks * 2);
		List<Long> candidates = evaluation.best().stream().map(RatedWork::artworkId).toList();
		ArtworkProfile artwork = sources.artwork(userId, recentWorks, candidates);

		Map<Long, String> styleNames = artwork.styles().stream()
				.collect(Collectors.toMap(StyleName::styleId, StyleName::displayName, (a, b) -> a));
		Map<Long, Long> ratings = evaluation.best().stream()
				.collect(Collectors.toMap(RatedWork::artworkId, RatedWork::ratingMilli, (a, b) -> a));
		long[] mentorings = mentorings(userId);

		Activity activity = new Activity(evaluation.comparedPairs(), artwork.works(), mentorings[0], mentorings[1],
				card.joinedAt().toInstant());
		List<Standing> standings = evaluation.standings().stream()
				.map(standing -> new Standing(String.valueOf(standing.styleId()), styleNames.get(standing.styleId()),
						standing.scoreMilli(), standing.rank(), standing.total(), standing.works()))
				.toList();
		List<RecentWork> recent = artwork.recent().stream()
				.map(work -> new RecentWork(work.artworkId(), work.title(), work.objectKey(),
						String.valueOf(work.styleId())))
				.toList();
		List<BestWork> best = artwork.picked().stream()
				.filter(work -> ratings.containsKey(work.artworkId()))
				.limit(bestWorks)
				.map(work -> new BestWork(work.artworkId(), work.title(), work.objectKey(),
						String.valueOf(work.styleId()), ratings.get(work.artworkId())))
				.toList();
		Card profileCard = new Card(card.handle(), card.nickname(), card.profileImage(), card.publicProfile(),
				card.mentor(), mentorSettings.find(userId).price(), card.joinedAt().toInstant());
		return new Profile(profileCard, activity, standings, recent, best, evaluation.totalMatches());
	}

	/**
	 * 멘토링 요청·답변 수(멘토링은 app 소유). <b>요청과 답변을 나눠 센다</b> — 한 숫자로 합치면 내가 물어본 것인지 내가 답해준
	 * 것인지 화면이 말을 못 한다. 답변은 <b>실제로 답한 것만</b> 센다.
	 */
	private long[] mentorings(long userId) {
		return jdbc.sql("""
						SELECT (SELECT count(*) FROM mentoring_threads t WHERE t.asker_id = :userId) AS asked,
						       (SELECT count(*) FROM mentoring_threads t
						         WHERE t.mentor_id = :userId AND t.status = 'ANSWERED') AS answered
						""")
				.param("userId", userId)
				.query((rs, row) -> new long[] {rs.getLong("asked"), rs.getLong("answered")})
				.single();
	}
}
