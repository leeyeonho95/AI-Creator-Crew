package com.ssafy.aicc.mentoring.service;

import java.time.YearMonth;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.MonthlyRankingPage;
import com.ssafy.aicc.evaluation.application.MonthlyRankingService;
import com.ssafy.aicc.evaluation.application.RankedMonthlyWork;

/**
 * 멘토 자격의 근거인 배지를 센다.
 *
 * <p>배지는 <b>시즌 상위 10%</b>에게 준다. 자격은 최근 {@value #WINDOW} 시즌 중
 * {@value #REQUIRED} 개 이상이고, <b>같은 화풍 안에서</b> 센다 — 같은 작품이 여러 시즌 받아도
 * 각각 센다.
 *
 * <p>⚠ <b>진행 중인 달에는 배지가 없다.</b> 순위가 내일 바뀌는데 그걸로 자격을 말할 수 없기
 * 때문이다({@code MonthlyRankingPage} 주석). 그래서 이번 달은 세지 않는다.
 *
 * <p>⚠ <b>지금은 거의 항상 0 이다.</b> 씨드 데이터가 전부 이번 달(진행 중)에 몰려 있고 그
 * 이전 달에는 투표가 없다. 계산이 틀린 것이 아니라 셀 것이 없는 것이다.
 *
 * <p>비용: 한 화풍당 {@value #WINDOW} 번 월별 랭킹을 읽는다. 목록이 아니라 <b>프로필 한
 * 사람</b>에만 쓴다 — 목록에서 멘토마다 돌리면 수백 번이 된다.
 */
@Component
public class MentorBadgeCounter {

	/** 자격을 볼 때 거슬러 보는 시즌 수 */
	public static final int WINDOW = 12;
	/** 그 안에서 필요한 배지 수 */
	public static final int REQUIRED = 3;
	/** 배지는 랭킹 대상의 상위 이 비율에게 준다 */
	private static final double TOP_RATIO = 0.1;

	private final MonthlyRankingService monthlyRankingService;

	public MentorBadgeCounter(MonthlyRankingService monthlyRankingService) {
		this.monthlyRankingService = monthlyRankingService;
	}

	/** 이 사람이 그 화풍에서 최근 {@value #WINDOW} 시즌 동안 받은 배지 수 */
	public long count(long mentorId, String styleId) {
		long styleTagId = Long.parseLong(styleId);
		// 이번 달은 아직 안 끝났다. 지난달부터 거슬러 센다
		YearMonth month = YearMonth.now(MonthlyRankingService.ZONE).minusMonths(1);

		long badges = 0;
		for (int i = 0; i < WINDOW; i++, month = month.minusMonths(1)) {
			badges += badgesIn(mentorId, styleTagId, month.toString());
		}
		return badges;
	}

	/**
	 * 그 달 상위 10% 안에 이 사람 작품이 몇 개 있었나.
	 *
	 * <p>분모는 <b>참여 수가 아니라 랭킹 대상 수</b>다(문서 §14). 20경기를 못 채운 작품은
	 * 순위에 없으므로 10% 의 기준에도 안 들어간다.
	 */
	private long badgesIn(long mentorId, long styleTagId, String month) {
		MonthlyRankingPage<RankedMonthlyWork> page =
				monthlyRankingService.works(styleTagId, month, null, cut(styleTagId, month));
		long cut = Math.max(1, Math.round(page.total() * TOP_RATIO));

		return page.items().stream()
				.filter(work -> work.rank() <= cut)
				.filter(work -> work.creatorId() == mentorId)
				.count();
	}

	/**
	 * 한 번에 몇 개를 읽을까.
	 *
	 * <p>상위 10% 만 보면 되므로 전부 읽을 필요가 없다. 다만 총수를 모르는 상태라 넉넉히
	 * 잡고 한 번 더 안 읽는다 — 배지 기준이 10% 라 100등까지면 1000개짜리 시즌도 덮는다.
	 */
	private static Integer cut(long styleTagId, String month) {
		return 100;
	}
}
