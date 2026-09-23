package com.ssafy.aicc.mentoring.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.rating.RatingTier;
import com.ssafy.aicc.mentoring.dto.MentorListResponse;
import com.ssafy.aicc.mentoring.dto.MentorProfileResponse;

/**
 * 멘토 찾기와 멘토 프로필(SC-18 · SC-19).
 *
 * <p><b>추천을 목록과 나눠서 내려준다.</b> 섞으면 왜 위에 있는지가 안 보인다. 추천 근거는
 * 「내 투표 기록」이다 — 이미 그 감각을 좋아한다는 것이 데이터로 증명된 상태라 가장 전환이
 * 잘 되는 경로다.
 *
 * <p><b>질의는 셋으로 끝낸다.</b> 사람·성적·대표작을 각각 한 번씩 읽고 자바에서 붙인다.
 * 멘토마다 돌리면 카드 수십 장에 질의가 수백 번이다.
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

	private static final long MILLI_PER_POINT = 1_000L;

	private final MentorQuery query;
	private final MentorBadgeCounter badgeCounter;
	private final ArtworkImageUrlResolver imageUrlResolver;

	public MentorDirectoryService(
			MentorQuery query,
			MentorBadgeCounter badgeCounter,
			ArtworkImageUrlResolver imageUrlResolver
	) {
		this.query = query;
		this.badgeCounter = badgeCounter;
		this.imageUrlResolver = imageUrlResolver;
	}

	/**
	 * @param sort {@code rating} 이면 성적순, {@code response} 면 잘 답하는 순
	 */
	@Transactional(readOnly = true)
	public MentorListResponse list(long viewerId, Long styleTagId, String sort) {
		List<MentorQuery.Card> cards = query.cards(viewerId, styleTagId);
		if (cards.isEmpty()) {
			return new MentorListResponse(List.of(), List.of(), 0);
		}
		List<Long> ids = cards.stream().map(MentorQuery.Card::userId).toList();

		Map<Long, List<MentorQuery.Standing>> standings = query.standings(ids).stream()
				.collect(Collectors.groupingBy(MentorQuery.Standing::mentorId));
		Map<Long, List<MentorQuery.Work>> works = query.topWorks(ids, CARD_WORKS).stream()
				.collect(Collectors.groupingBy(MentorQuery.Work::mentorId));

		List<MentorListResponse.Card> all = cards.stream()
				.map(card -> toCard(card, standings.getOrDefault(card.userId(), List.of()),
						works.getOrDefault(card.userId(), List.of())))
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

	@Transactional(readOnly = true)
	public MentorProfileResponse profile(long viewerId, long mentorId) {
		MentorQuery.Card card = query.card(viewerId, mentorId)
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "멘토를 찾을 수 없습니다."));

		List<Long> one = List.of(mentorId);
		List<MentorQuery.Standing> standings = query.standings(one);
		List<MentorQuery.Work> works = query.topWorks(one, PROFILE_WORKS);

		List<MentorProfileResponse.Credential> credentials = standings.stream()
				.map(standing -> new MentorProfileResponse.Credential(
						standing.styleId(),
						RatingTier.ofMilli(standing.scoreMilli()).name(),
						standing.works(),
						badgeCounter.count(mentorId, standing.styleId()),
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
				MentorBadgeCounter.WINDOW,
				MentorBadgeCounter.REQUIRED,
				works.stream()
						.map(work -> new MentorProfileResponse.BestWork(
								String.valueOf(work.artworkId()),
								work.title(),
								imageUrlResolver.resolve(work.objectKey()),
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

	private MentorListResponse.Card toCard(
			MentorQuery.Card card,
			List<MentorQuery.Standing> standings,
			List<MentorQuery.Work> works
	) {
		String topTier = standings.stream()
				.max(Comparator.comparingLong(MentorQuery.Standing::scoreMilli))
				.map(standing -> RatingTier.ofMilli(standing.scoreMilli()).name())
				// 자격 화풍이 하나도 없으면 최하 티어로 둔다. 스키마가 null 을 안 받는다
				.orElse(RatingTier.ofMilli(0).name());

		return new MentorListResponse.Card(
				String.valueOf(card.userId()),
				card.handle(),
				card.nickname(),
				imageUrl(card.profileImageKey()),
				topTier,
				standings.stream().map(MentorQuery.Standing::styleId).toList(),
				card.price(),
				card.responseRate(),
				card.responseHours(),
				card.answeredCount(),
				works.stream()
						.map(work -> new MentorListResponse.Work(
								String.valueOf(work.artworkId()),
								imageUrlResolver.resolve(work.objectKey())))
						.toList(),
				card.acceptingToday(),
				// 0 이면 추천 근거가 없다. 화면이 null 을 「없음」으로 읽는다
				card.pickedByMe() == 0 ? null : card.pickedByMe(),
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

	private static long topScore(List<MentorQuery.Standing> standings) {
		return standings.stream()
				.mapToLong(MentorQuery.Standing::scoreMilli)
				.max()
				.orElse(0L) / MILLI_PER_POINT;
	}

	/** 저장된 것은 오브젝트 키다. 주소는 서명이 붙고 만료되므로 여기서 푼다. */
	private String imageUrl(String objectKey) {
		return objectKey == null || objectKey.isBlank() ? null : imageUrlResolver.resolve(objectKey);
	}
}
