package com.ssafy.aicc.evaluation.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.api.CursorPageResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.application.MonthlyRankingPage;
import com.ssafy.aicc.evaluation.application.MonthlyRankingService;
import com.ssafy.aicc.evaluation.application.RankedCreator;
import com.ssafy.aicc.evaluation.application.RankedMonthlyCreator;
import com.ssafy.aicc.evaluation.application.RankedMonthlyWork;
import com.ssafy.aicc.evaluation.application.RankedWork;
import com.ssafy.aicc.evaluation.application.RankingPage;
import com.ssafy.aicc.evaluation.application.RankingQueryService;
import com.ssafy.aicc.evaluation.dto.MonthlyRankPageResponse;
import com.ssafy.aicc.evaluation.dto.MonthlyRankedCreatorResponse;
import com.ssafy.aicc.evaluation.dto.MonthlyRankedWorkResponse;
import com.ssafy.aicc.evaluation.dto.MyRankingResponse;
import com.ssafy.aicc.evaluation.dto.RankedCreatorResponse;
import com.ssafy.aicc.evaluation.dto.RankedWorkResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 스타일별 랭킹 조회(api.md 3.2~3.4). 경기 20회 이상만 목록에 오른다(RTG-04).
 *
 * <p>`/works`와 `/creators`는 공개이고 `/me`만 로그인이 필요하다. Security의 GET 공개 목록에
 * `/api/rankings/**`가 있어 `/me`도 함께 열려 있었고, 그대로 두면 인증 주체가 null이 되어 500이 나간다.
 * 그래서 `/me`를 공개 목록보다 앞에서 `authenticated()`로 잡는다.
 */
@Tag(name = "Ranking", description = "랭킹 조회 API")
@RestController
@RequestMapping("/api/rankings")
public class RankingController {

	private final RankingQueryService rankingQueryService;
	private final MonthlyRankingService monthlyRankingService;

	public RankingController(
			RankingQueryService rankingQueryService,
			MonthlyRankingService monthlyRankingService
	) {
		this.rankingQueryService = rankingQueryService;
		this.monthlyRankingService = monthlyRankingService;
	}

	@Operation(summary = "스타일별 작품 랭킹")
	@GetMapping("/works")
	public ApiResponse<CursorPageResponse<RankedWorkResponse>> works(
			@RequestParam long style,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit
	) {
		RankingPage<RankedWork> page = rankingQueryService.works(style, cursor, limit);
		List<RankedWorkResponse> items = page.items().stream().map(RankedWorkResponse::from).toList();
		return ApiResponse.of(
				CursorPageResponse.withTotal(items, page.nextCursor(), page.hasNext(), page.total()));
	}

	@Operation(summary = "스타일별 창작자 랭킹")
	@GetMapping("/creators")
	public ApiResponse<CursorPageResponse<RankedCreatorResponse>> creators(
			@RequestParam long style,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit
	) {
		RankingPage<RankedCreator> page = rankingQueryService.creators(style, cursor, limit);
		List<RankedCreatorResponse> items = page.items().stream().map(RankedCreatorResponse::from).toList();
		return ApiResponse.of(
				CursorPageResponse.withTotal(items, page.nextCursor(), page.hasNext(), page.total()));
	}

	/**
	 * 월별 작품 랭킹. 누적과 <b>세는 값이 다르다</b> — 그 달 경기만으로 1000부터 다시 계산한 Elo다.
	 *
	 * <p>저장된 레이팅을 읽지 않고 그 달 경기를 재생한다. 체인에 봉인된 `rankingHash`와 같은 규칙이다.
	 */
	@Operation(summary = "스타일별 월별 작품 랭킹 (그 달 Elo)")
	@GetMapping("/monthly/works")
	public ApiResponse<MonthlyRankPageResponse<MonthlyRankedWorkResponse>> monthlyWorks(
			@RequestParam long style,
			@RequestParam(required = false) String month,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit
	) {
		MonthlyRankingPage<RankedMonthlyWork> page =
				monthlyRankingService.works(style, month, cursor, limit);
		List<MonthlyRankedWorkResponse> items =
				page.items().stream().map(MonthlyRankedWorkResponse::from).toList();
		return ApiResponse.of(MonthlyRankPageResponse.of(
				page.month(), page.ongoing(), page.entered(),
				items, page.nextCursor(), page.hasNext(), page.total()));
	}

	/**
	 * 월별 창작자 랭킹. 점수는 그 달 20경기를 채운 작품의 상위 3작 평균이고, 모자란 자리는
	 * 초기 레이팅으로 채운다. 자격은 20경기 채운 작품 1개 이상이다.
	 *
	 * <p>누적과 달리 「작품 3개 이상」을 걸지 않는다. 한 달치라 그 조건을 걸면 스타일마다 3~4명만
	 * 남아 목록이 성립하지 않는다.
	 */
	@Operation(summary = "스타일별 월별 창작자 랭킹 (상위 3작 평균)")
	@GetMapping("/monthly/creators")
	public ApiResponse<MonthlyRankPageResponse<MonthlyRankedCreatorResponse>> monthlyCreators(
			@RequestParam long style,
			@RequestParam(required = false) String month,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit
	) {
		MonthlyRankingPage<RankedMonthlyCreator> page =
				monthlyRankingService.creators(style, month, cursor, limit);
		List<MonthlyRankedCreatorResponse> items =
				page.items().stream().map(MonthlyRankedCreatorResponse::from).toList();
		return ApiResponse.of(MonthlyRankPageResponse.of(
				page.month(), page.ongoing(), page.entered(),
				items, page.nextCursor(), page.hasNext(), page.total()));
	}

	@Operation(summary = "내 랭킹 위치와 남은 경기 수")
	@GetMapping("/me")
	public ApiResponse<MyRankingResponse> me(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@RequestParam long style
	) {
		return ApiResponse.of(MyRankingResponse.from(
				rankingQueryService.me(style, principal.userId())));
	}
}
