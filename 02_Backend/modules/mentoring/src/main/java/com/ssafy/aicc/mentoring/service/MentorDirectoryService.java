package com.ssafy.aicc.mentoring.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.composition.MentorFragments;
import com.ssafy.aicc.common.composition.MentorFragments.CreatorDetail;
import com.ssafy.aicc.common.composition.MentorFragments.Standing;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.mentoring.dto.MentorListResponse;
import com.ssafy.aicc.mentoring.dto.MentorProfileResponse;
import com.ssafy.aicc.mentoring.port.MentorEvaluation;
import com.ssafy.aicc.mentoring.port.MentoringImageUrls;

/**
 * 멘토 찾기와 멘토 프로필(SC-18 · SC-19).
 *
 * <p><b>추천을 목록과 나눠서 내려준다.</b> 섞으면 왜 위에 있는지가 안 보인다. 추천 근거는 「내 투표 기록」이다 — 이미 그 감각을
 * 좋아한다는 것이 데이터로 증명된 상태라 가장 전환이 잘 되는 경로다.
 *
 * <p><b>조립한다(6단계 정책 2).</b> 사람·설정·응답 지표는 Mentoring 이 읽고, 성적 자격·화풍별 성적·대표작·「내가 뽑은 횟수」는
 * Evaluation 에 한 번에 묻는다. 멘토마다 부르지 않는다.
 *
 * <p><b>트랜잭션으로 감싸지 않는다.</b> Evaluation 응답을 기다리는 동안 DB 연결을 쥐고 있으면, Evaluation 이 느릴 때 목록 요청만으로
 * 연결 풀이 바닥나 요청 생성·답변까지 막힌다. 읽기 조회는 각자 자동 커밋으로 돈다.
 */
@Service
public class MentorDirectoryService {

	/** 카드에 거는 대표작 수. 격자 한 줄이다 */
	private static final int CARD_WORKS = 3;
	/** 프로필의 대표작. 공개 프로필과 같은 수 */
	private static final int PROFILE_WORKS = 6;
	private static final int PROFILE_ANSWERS = 5;
	/** 추천으로 끌어올릴 최대 인원. 더 많으면 「추천」이 아니라 또 하나의 목록이 된다 */
	private static final int RECOMMENDED_MAX = 3;
	/** 성적이 하나도 없는 멘토 카드에 거는 최하 티어({@code RatingTier.ofMilli(0)}). 화면 스키마가 null 을 받지 않는다 */
	private static final String LOWEST_TIER = "BRONZE";

	private static final long MILLI_PER_POINT = 1_000L;

	private final MentorQuery query;
	private final MentorEvaluation evaluation;
	private final MentoringImageUrls imageUrls;

	public MentorDirectoryService(MentorQuery query, MentorEvaluation evaluation, MentoringImageUrls imageUrls) {
		this.query = query;
		this.evaluation = evaluation;
		this.imageUrls = imageUrls;
	}

	/**
	 * @param styleTagId 화풍으로 거를 때. 그 화풍에 자격이 있는 사람만 남고, 추천 근거도 그 화풍에서 뽑은 횟수로 바뀐다
	 * @param sort       {@code rating} 이면 성적순, {@code response} 면 잘 답하는 순
	 */
	public MentorListResponse list(long viewerId, Long styleTagId, String sort) {
		/* 화풍을 고르면 그 화풍에 자격이 있는 사람만 남는다. 수동 부여(is_mentor)는 화풍 자격을 대신하지 못한다 */
		List<Long> qualified = evaluation.qualifiedCreators(styleTagId);
		List<MentorQuery.Card> cards = query.cards(viewerId, qualified, styleTagId == null);
		if (cards.isEmpty()) {
			return new MentorListResponse(List.of(), List.of(), 0);
		}
		Map<Long, CreatorDetail> details = details(
				cards.stream().map(MentorQuery.Card::userId).toList(), viewerId, styleTagId, CARD_WORKS, false);

		List<MentorListResponse.Card> all = cards.stream()
				.map(card -> toCard(card, details.get(card.userId())))
				.sorted(order(sort))
				.toList();

		/* 추천은 목록에서 빼지 않는다. 빼면 「추천에서 봤는데 목록에 없다」가 된다 —
		   같은 사람이 위에 한 번 더 보이는 편이 헷갈리지 않는다 */
		List<MentorListResponse.Card> recommended = all.stream()
				.filter(card -> card.pickedByMe() != null && card.pickedByMe() > 0)
				.sorted(Comparator.comparingLong(
						(MentorListResponse.Card card) -> card.pickedByMe()).reversed())
				.limit(RECOMMENDED_MAX)
				.toList();

		return new MentorListResponse(recommended, all, all.size());
	}

	public MentorProfileResponse profile(long viewerId, long mentorId) {
		CreatorDetail detail = details(List.of(mentorId), viewerId, null, PROFILE_WORKS, true).get(mentorId);
		List<Standing> standings = detail.standings();
		MentorQuery.Card card = query.card(viewerId, mentorId, !standings.isEmpty())
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "멘토를 찾을 수 없습니다."));

		List<MentorProfileResponse.Credential> credentials = standings.stream()
				.map(standing -> new MentorProfileResponse.Credential(
						standing.styleId(),
						standing.tier(),
						standing.works(),
						standing.badges() == null ? 0 : standing.badges(),
						standing.scoreMilli() / MILLI_PER_POINT))
				.toList();

		return new MentorProfileResponse(
				String.valueOf(card.userId()),
				card.handle(),
				card.nickname(),
				imageUrl(card.profileImageKey()),
				card.walletAddress(),
				card.price(),
				card.responseRate(),
				card.responseHours(),
				card.answeredCount(),
				credentials,
				MentorFragments.BADGE_WINDOW,
				MentorFragments.BADGE_REQUIRED,
				detail.works().stream()
						.map(work -> new MentorProfileResponse.BestWork(
								String.valueOf(work.artworkId()),
								work.title(),
								imageUrls.resolve(work.objectKey()),
								work.styleId(),
								work.ratingMilli() / MILLI_PER_POINT))
						.toList(),
				query.archivedAnswers(mentorId, PROFILE_ANSWERS).stream()
						.map(answer -> new MentorProfileResponse.AnswerPreview(
								String.valueOf(answer.threadId()),
								answer.styleId(),
								answer.question(),
								answer.excerpt(),
								answer.helpful(),
								answer.at()))
						.toList(),
				card.acceptingToday());
	}

	/** Evaluation 에 한 번에 묻는다. 한 번에 받는 수를 넘으면 나눠 묻는다 */
	private Map<Long, CreatorDetail> details(
			List<Long> ids, long viewerId, Long styleTagId, int perCreator, boolean badges) {
		Map<Long, CreatorDetail> found = new java.util.HashMap<>();
		for (int from = 0; from < ids.size(); from += MentorFragments.MAX_BATCH) {
			List<Long> chunk = ids.subList(from, Math.min(ids.size(), from + MentorFragments.MAX_BATCH));
			found.putAll(evaluation.details(chunk, viewerId, styleTagId, perCreator, badges).stream()
					.collect(Collectors.toMap(CreatorDetail::creatorId, Function.identity(), (a, b) -> a)));
		}
		// Evaluation 이 한 사람을 빠뜨리면 성적이 없는 것으로 본다(물은 사람은 모두 오는 계약이다)
		ids.forEach(id -> found.putIfAbsent(id, new CreatorDetail(id, 0, List.of(), List.of())));
		return found;
	}

	private MentorListResponse.Card toCard(MentorQuery.Card card, CreatorDetail detail) {
		List<Standing> standings = detail.standings();
		String topTier = standings.stream()
				.max(Comparator.comparingLong(Standing::scoreMilli))
				.map(Standing::tier)
				// 자격 화풍이 하나도 없으면 최하 티어로 둔다. 스키마가 null 을 안 받는다
				.orElse(LOWEST_TIER);

		return new MentorListResponse.Card(
				String.valueOf(card.userId()),
				card.handle(),
				card.nickname(),
				imageUrl(card.profileImageKey()),
				topTier,
				standings.stream().map(Standing::styleId).toList(),
				card.price(),
				card.responseRate(),
				card.responseHours(),
				card.answeredCount(),
				detail.works().stream()
						.map(work -> new MentorListResponse.Work(
								String.valueOf(work.artworkId()),
								imageUrls.resolve(work.objectKey())))
						.toList(),
				card.acceptingToday(),
				// 0 이면 추천 근거가 없다. 화면이 null 을 「없음」으로 읽는다
				detail.pickedByMe() == 0 ? null : detail.pickedByMe(),
				topScore(standings));
	}

	/**
	 * 정렬.
	 *
	 * <p>{@code response} 는 응답률이 먼저고 같으면 빠른 쪽이다. 응답률만 보면 한 건 받아
	 * 한 건 답한 사람이 100% 로 맨 위에 선다 — 답변 수를 뒤에 놓아 가른다.
	 */
	private static Comparator<MentorListResponse.Card> order(String sort) {
		if ("response".equalsIgnoreCase(sort)) {
			return Comparator
					.comparingDouble(MentorListResponse.Card::responseRate).reversed()
					.thenComparing(Comparator.comparingLong(MentorListResponse.Card::answered).reversed())
					.thenComparing(card -> card.responseHours() == null
							? Double.MAX_VALUE : card.responseHours());
		}
		return Comparator.comparingLong(MentorListResponse.Card::topScore).reversed()
				.thenComparing(MentorListResponse.Card::userId);
	}

	private static long topScore(List<Standing> standings) {
		return standings.stream()
				.mapToLong(Standing::scoreMilli)
				.max()
				.orElse(0L) / MILLI_PER_POINT;
	}

	/** 저장된 것은 오브젝트 키다. 주소는 서명이 붙고 만료되므로 여기서 푼다. */
	private String imageUrl(String objectKey) {
		return objectKey == null || objectKey.isBlank() ? null : imageUrls.resolve(objectKey);
	}
}
