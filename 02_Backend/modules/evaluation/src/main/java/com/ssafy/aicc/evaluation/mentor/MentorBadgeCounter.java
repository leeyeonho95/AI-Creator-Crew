package com.ssafy.aicc.evaluation.mentor;

import java.time.YearMonth;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.MentorFragments;
import com.ssafy.aicc.evaluation.application.MonthlyRankingPage;
import com.ssafy.aicc.evaluation.application.MonthlyRankingService;
import com.ssafy.aicc.evaluation.application.RankedMonthlyWork;
import com.ssafy.aicc.evaluation.application.RankingQueryService;
import com.ssafy.aicc.evaluation.application.StyleCatalog;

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
	public static final int WINDOW = MentorFragments.BADGE_WINDOW;
	/** 그 안에서 필요한 배지 수 */
	public static final int REQUIRED = MentorFragments.BADGE_REQUIRED;
	/** 배지는 랭킹 대상의 상위 이 비율에게 준다 */
	private static final double TOP_RATIO = 0.1;

	/**
	 * 한 번에 읽는 수.
	 *
	 * <p><b>랭킹이 받는 최대치를 넘기면 안 된다.</b> 전에 100 을 박아 뒀는데
	 * {@code RankingQueryService.MAX_LIMIT} 이 50 이라 첫 달 첫 화풍에서 바로
	 * {@code INVALID_REQUEST} 가 났다 — <b>멘토 프로필이 한 장도 안 열렸다.</b> 숫자를 여기
	 * 적지 않고 랭킹 쪽 상수를 그대로 쓴다.
	 */
	private static final int PAGE = RankingQueryService.MAX_LIMIT;

	private final MonthlyRankingService monthlyRankingService;
	private final StyleCatalog styleCatalog;

	public MentorBadgeCounter(
			MonthlyRankingService monthlyRankingService, StyleCatalog styleCatalog) {
		this.monthlyRankingService = monthlyRankingService;
		this.styleCatalog = styleCatalog;
	}

	/** 이 사람이 그 화풍에서 최근 {@value #WINDOW} 시즌 동안 받은 배지 수 */
	public long count(long mentorId, String styleId) {
		long styleTagId = Long.parseLong(styleId);
		/* 성적은 과거 작품에 붙어 있어서 **지금은 꺼진 화풍**에도 남는다. 랭킹은 꺼진 화풍을
		   물으면 STYLE_NOT_FOUND 로 거절하므로, 여기서 먼저 걸러 프로필을 통째로 죽이지
		   않는다 — 배지는 프로필의 곁다리지 프로필 자체가 아니다 */
		if (!styleCatalog.isActiveStyle(styleTagId)) {
			return 0;
		}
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
	 *
	 * <p>상위 10% 가 한 쪽을 넘으면 커서로 이어 읽는다. 500작이 넘는 시즌에서 한 쪽만 보고
	 * 끊으면 <b>배지를 조용히 적게 센다</b> — 자격을 판정하는 수라 조용히 틀리면 안 된다.
	 */
	private long badgesIn(long mentorId, long styleTagId, String month) {
		MonthlyRankingPage<RankedMonthlyWork> page =
				monthlyRankingService.works(styleTagId, month, null, PAGE);
		if (page.total() == 0) {
			return 0;
		}
		long cut = Math.max(1, Math.round(page.total() * TOP_RATIO));

		long badges = 0;
		long seen = 0;
		while (true) {
			for (RankedMonthlyWork work : page.items()) {
				if (work.rank() > cut) {
					// 순위순이라 한 번 넘으면 뒤는 다 넘는다
					return badges;
				}
				if (work.creatorId() == mentorId) {
					badges++;
				}
			}
			seen += page.items().size();
			if (!page.hasNext() || page.nextCursor() == null || seen >= cut) {
				return badges;
			}
			page = monthlyRankingService.works(styleTagId, month, page.nextCursor(), PAGE);
		}
	}
}
