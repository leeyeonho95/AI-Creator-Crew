package com.ssafy.aicc.admin.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.admin.dto.AdminDashboardResponse;
import com.ssafy.aicc.admin.dto.AdminStyleStatResponse;
import com.ssafy.aicc.artwork.review.ReviewQueueQuery;
import com.ssafy.aicc.evaluation.application.MonthlyRankingService;

/**
 * 운영 콘솔(SC-29 · ADM-01).
 *
 * <p><b>새로 세는 것이 거의 없다.</b> 검수 대기열·화풍 지표·제재 목록은 각 화면이 쓰는 조회를
 * 그대로 다시 쓴다. 같은 숫자를 두 곳에서 따로 세면 화면마다 값이 달라진다.
 *
 * <p><b>집계를 고치는 기능은 없다.</b> 컨트랙트에 그런 함수가 없으므로 화면에도 API 에도 없다.
 */
@Service
public class AdminDashboardService {

	/** 대시보드에 거는 제재 목록 길이. 훑어보는 자리라 길면 읽지 못한다. */
	private static final int ABUSE_LIMIT = 10;

	/** 시각 계산은 KST 로 한다. 월별 랭킹이 쓰는 것과 같은 기준이어야 월 경계가 어긋나지 않는다. */
	private static final ZoneId ZONE = MonthlyRankingService.ZONE;

	private final ReviewQueueQuery reviewQueue;
	private final AdminDashboardQuery dashboardQuery;
	private final AdminStyleQuery styleQuery;
	private final AdminUserQuery userQuery;
	private final Clock clock;

	public AdminDashboardService(
			ReviewQueueQuery reviewQueue,
			AdminDashboardQuery dashboardQuery,
			AdminStyleQuery styleQuery,
			AdminUserQuery userQuery,
			Clock clock
	) {
		this.reviewQueue = reviewQueue;
		this.dashboardQuery = dashboardQuery;
		this.styleQuery = styleQuery;
		this.userQuery = userQuery;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public AdminDashboardResponse load() {
		ZonedDateTime now = clock.instant().atZone(ZONE);

		ReviewQueueQuery.Counts counts = reviewQueue.counts();
		AdminDashboardQuery.Today today = dashboardQuery.today(
				now.toLocalDate().atStartOfDay(ZONE).toInstant());

		List<AdminStyleStatResponse> styles = styleQuery.findAll().stream()
				.map(AdminStyleStatResponse::from)
				.toList();

		List<AdminDashboardResponse.Suspect> abuse = userQuery.findSanctioned(ABUSE_LIMIT).stream()
				.map(AdminDashboardService::suspect)
				.toList();

		return new AdminDashboardResponse(
				// 신고는 표가 없어 0 이다. 0 건인 것과 기능이 없는 것을 화면은 구별하지 못한다.
				new AdminDashboardResponse.Queue(counts.pending(), 0L, counts.appeal()),
				new AdminDashboardResponse.Today(
						today.signups(), today.uploads(), today.sessions(), today.generates()),
				styles,
				abuse,
				season(now));
	}

	/**
	 * 판정 근거를 문장으로 만든다.
	 *
	 * <p>측정되지 않은 값은 <b>빼고 쓴다.</b> 「골드 통과율 0%」로 적으면 아직 골드 쌍을 만나지
	 * 못한 사람이 전부 틀린 사람으로 보인다.
	 */
	private static AdminDashboardResponse.Suspect suspect(AdminUserQuery.Row row) {
		StringBuilder reason = new StringBuilder();
		reason.append("작품 ").append(row.works()).append("개");
		reason.append(", 투표 ").append(String.format("%,d", row.votes())).append("회");
		if (row.goldPassRate() != null) {
			reason.append(", 골드 통과율 ").append(Math.round(row.goldPassRate() * 100)).append("%");
		}
		if (row.secPerPair() != null) {
			reason.append(", 쌍당 ").append(row.secPerPair()).append("초");
		}
		if (row.note() != null && !row.note().isBlank()) {
			reason.append(" — ").append(row.note());
		}
		return new AdminDashboardResponse.Suspect(
				row.handle(), row.nickname(), reason.toString(), row.status().name());
	}

	/**
	 * 시즌은 월이다.
	 *
	 * <p>시즌 표가 없어 현재 월에서 만든다. 번호는 {@code YYYYMM} 이다 - 시즌이 「스타일 x 월」
	 * 이므로 월이 곧 시즌이고, 임의의 기준점을 정하지 않아도 된다. 봉인 경로가 생기면 같은
	 * 규칙을 써야 화면과 체인의 번호가 맞는다.
	 */
	private static AdminDashboardResponse.Season season(ZonedDateTime now) {
		LocalDate today = now.toLocalDate();
		LocalDate boundary = today.withDayOfMonth(1).plusMonths(1);
		ZonedDateTime sealAt = boundary.atStartOfDay(ZONE);

		return new AdminDashboardResponse.Season(
				today.getYear() * 100 + today.getMonthValue(),
				ChronoUnit.DAYS.between(today, boundary),
				OffsetDateTime.ofInstant(sealAt.toInstant(), ZONE));
	}
}
