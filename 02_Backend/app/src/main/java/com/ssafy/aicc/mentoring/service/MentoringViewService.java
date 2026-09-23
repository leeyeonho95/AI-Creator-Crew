package com.ssafy.aicc.mentoring.service;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.dto.MentorInboxResponse;
import com.ssafy.aicc.mentoring.dto.MentoringThreadResponse;
import com.ssafy.aicc.mentoring.dto.MyMentoringsResponse;

/**
 * 읽기 화면 셋(SC-21 · SC-22)을 조립한다.
 *
 * <p>질의는 {@link MentoringQuery} 가 하고 여기서는 <b>시간과 주소만 계산한다</b> —
 * 남은 분과 썸네일 서명 주소다. 둘 다 DB 에 둘 수 없는 값이다(시간은 흐르고 서명은 만료된다).
 */
@Service
public class MentoringViewService {

	/**
	 * 공개 아카이브 열람료 분배. <b>퍼센트다.</b>
	 *
	 * <p>⚠ <b>미결 13.</b> 팀에서 확정한 값이 아니라 임시로 둔다. 화면이 「멘토 70% · 나 30%」로
	 * 그대로 찍으므로 바꾸려면 여기만 고치면 된다. 정해지면 설정으로 빼는 것이 맞다.
	 */
	private static final int ARCHIVE_SHARE_MENTOR = 70;
	private static final int ARCHIVE_SHARE_ASKER = 100 - ARCHIVE_SHARE_MENTOR;

	private final MentoringQuery query;
	private final ArtworkImageUrlResolver imageUrlResolver;
	private final Clock clock;

	public MentoringViewService(
			MentoringQuery query, ArtworkImageUrlResolver imageUrlResolver, Clock clock) {
		this.query = query;
		this.imageUrlResolver = imageUrlResolver;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public MentorInboxResponse inbox(long mentorId) {
		MentoringQuery.Counters counters = query.counters(mentorId);
		List<MentorInboxResponse.Item> items = query.inbox(mentorId).stream()
				.map(row -> new MentorInboxResponse.Item(
						String.valueOf(row.threadId()),
						row.status(),
						new MentorInboxResponse.Asker(row.askerHandle(), row.askerNickname()),
						row.styleId(),
						row.question(),
						work(row),
						row.price(),
						row.askedAt(),
						// 끝난 건은 0 이다. 화면이 「곧 반환」을 안 그리게
						minutesLeft(row) == null ? 0L : minutesLeft(row),
						row.escrowRequestId()))
				.toList();

		return new MentorInboxResponse(
				items, counters.todayCount(), counters.dailyLimit(), counters.responseRate());
	}

	@Transactional(readOnly = true)
	public MyMentoringsResponse mine(long askerId) {
		return new MyMentoringsResponse(query.mine(askerId).stream()
				.map(row -> new MyMentoringsResponse.Item(
						String.valueOf(row.threadId()),
						row.status(),
						row.mentorNickname(),
						row.styleId(),
						row.price(),
						minutesLeft(row)))
				.toList());
	}

	@Transactional(readOnly = true)
	public MentoringThreadResponse thread(long threadId, long viewerId) {
		MentoringQuery.Detail detail = query.thread(threadId, viewerId)
				// 남의 대화는 없는 것처럼 답한다. 403 이면 그 번호가 있다는 사실이 샌다
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "요청을 찾을 수 없습니다."));
		MentoringQuery.Row row = detail.row();

		return new MentoringThreadResponse(
				String.valueOf(row.threadId()),
				row.status(),
				row.mentorId() == viewerId ? "mentor" : "asker",
				new MentoringThreadResponse.Party(
						String.valueOf(row.mentorId()), row.mentorHandle(), row.mentorNickname()),
				new MentoringThreadResponse.Party(
						String.valueOf(row.askerId()), row.askerHandle(), row.askerNickname()),
				row.styleId(),
				row.question(),
				detailWork(detail),
				row.price(),
				row.askedAt(),
				answer(detail),
				detail.helpful(),
				detail.archived(),
				new MentoringThreadResponse.ArchiveShare(ARCHIVE_SHARE_MENTOR, ARCHIVE_SHARE_ASKER),
				minutesLeft(row),
				row.escrowRequestId());
	}

	/**
	 * 남은 시간(분).
	 *
	 * <p><b>끝난 건에는 없다.</b> 거절·답변·만료된 건에 「12시간 남음」이 뜨면 아직 기다려야 하는
	 * 줄 안다. 음수도 0 으로 내린다 — 「-3분 남음」은 말이 안 된다.
	 */
	private Long minutesLeft(MentoringQuery.Row row) {
		if (!MentoringStatus.valueOf(row.status()).isOpen()) {
			return null;
		}
		long minutes = Duration.between(clock.instant(), row.expiresAt()).toMinutes();
		return Math.max(0L, minutes);
	}

	private MentorInboxResponse.Work work(MentoringQuery.Row row) {
		if (row.artworkId() == null || row.objectKey() == null) {
			return null;
		}
		return new MentorInboxResponse.Work(
				String.valueOf(row.artworkId()), imageUrlResolver.resolve(row.objectKey()));
	}

	private MentoringThreadResponse.Work detailWork(MentoringQuery.Detail detail) {
		MentoringQuery.Row row = detail.row();
		if (row.artworkId() == null || row.objectKey() == null) {
			return null;
		}
		return new MentoringThreadResponse.Work(
				String.valueOf(row.artworkId()),
				imageUrlResolver.resolve(row.objectKey()),
				detail.artworkWidth() == null ? 0 : detail.artworkWidth(),
				detail.artworkHeight() == null ? 0 : detail.artworkHeight());
	}

	/**
	 * 답변. 아직 없으면 null 이다.
	 *
	 * <p>붙인 그림은 <b>아직 비어 있다</b> — 표({@code mentoring_answer_images})는 V22 에 세워
	 * 뒀지만 올리는 경로를 안 만들었다. 스키마가 배열이라 빈 배열이면 화면이 선다.
	 */
	private static MentoringThreadResponse.Answer answer(MentoringQuery.Detail detail) {
		if (detail.answerText() == null) {
			return null;
		}
		return new MentoringThreadResponse.Answer(
				detail.answerText(), List.of(), detail.answeredAt());
	}
}
