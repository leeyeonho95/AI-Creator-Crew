package com.ssafy.aicc.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.admin.dto.AdminDashboardResponse;
import com.ssafy.aicc.admin.dto.AdminStyleStatResponse;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkOverview;
import com.ssafy.aicc.evaluation.application.MonthlyRankingService;

/**
 * 운영 콘솔(SC-29 · ADM-01).
 *
 * <p><b>새로 세는 것이 거의 없다.</b> 검수 대기열·화풍 지표·제재 목록은 각 화면이 쓰는 조회를
 * 그대로 다시 쓴다. 같은 숫자를 두 곳에서 따로 세면 화면마다 값이 달라진다.
 *
 * <p><b>집계를 고치는 기능은 없다.</b> 컨트랙트에 그런 함수가 없으므로 화면에도 API 에도 없다.
 *
 * <p>칸마다 주인 서비스가 다르다(결정 #37 §3.2). <b>이 화면은 503 을 내지 않는다</b> — 조각마다 따로 받고, 응답하지 않은 조각의
 * 칸은 0(목록은 빈 배열)으로 두고 {@code unavailable} 에 적는다. 운영자가 한 서비스 장애 때문에 나머지까지 못 보면 안 된다.
 */
@Service
public class AdminDashboardService {

	/** 대시보드에 거는 제재 목록 길이. 훑어보는 자리라 길면 읽지 못한다. */
	private static final int ABUSE_LIMIT = 10;

	/** 시각 계산은 KST 로 한다. 월별 랭킹이 쓰는 것과 같은 기준이어야 월 경계가 어긋나지 않는다. */
	private static final ZoneId ZONE = MonthlyRankingService.ZONE;

	private static final Logger log = LoggerFactory.getLogger(AdminDashboardService.class);

	private final AdminSources sources;
	private final AdminDashboardQuery dashboardQuery;
	private final AdminStyleQuery styleQuery;
	private final AdminUserQuery userQuery;
	private final Clock clock;

	public AdminDashboardService(
			AdminSources sources,
			AdminDashboardQuery dashboardQuery,
			AdminStyleQuery styleQuery,
			AdminUserQuery userQuery,
			Clock clock
	) {
		this.sources = sources;
		this.dashboardQuery = dashboardQuery;
		this.styleQuery = styleQuery;
		this.userQuery = userQuery;
		this.clock = clock;
	}

	// 트랜잭션을 걸지 않는다. 조각을 주인 서비스에서 받는다 — HTTP 를 기다리며 DB 연결을 붙잡지 않는다
	public AdminDashboardResponse load() {
		ZonedDateTime now = clock.instant().atZone(ZONE);
		Instant midnight = now.toLocalDate().atStartOfDay(ZONE).toInstant();
		TreeSet<String> unavailable = new TreeSet<>();

		// 응답하지 않은 조각의 칸은 null 이다 — 0 으로 지어내지 않는다(결정 #37 보강)
		ArtworkOverview artwork = part("ARTWORK", unavailable, () -> sources.artworkOverview(midnight), null);
		Long sessions = part("EVALUATION", unavailable, () -> sources.sessionsSince(midnight), null);
		Long generates = part("STUDIO", unavailable, () -> sources.generatesSince(midnight), null);

		AdminStyleQuery.Styles styleStats = part("ARTWORK", unavailable, styleQuery::findAll,
				new AdminStyleQuery.Styles(List.of(), List.of()));
		unavailable.addAll(styleStats.unavailable());
		List<AdminStyleStatResponse> styles = styleStats.rows().stream()
				.map(row -> AdminStyleStatResponse.from(row, styleStats.unavailable()))
				.toList();

		AdminUserQuery.Listing sanctioned = part("IDENTITY", unavailable, () -> userQuery.findSanctioned(ABUSE_LIMIT),
				new AdminUserQuery.Listing(List.of(), 0, List.of()));
		unavailable.addAll(sanctioned.unavailable());
		List<AdminDashboardResponse.Suspect> abuse = sanctioned.rows().stream()
				.map(AdminDashboardService::suspect)
				.toList();

		return new AdminDashboardResponse(
				// 신고는 표가 없어 0 이다. 0 건인 것과 기능이 없는 것을 화면은 구별하지 못한다.
				new AdminDashboardResponse.Queue(artwork == null ? null : artwork.reviewPending(), 0L,
						artwork == null ? null : artwork.reviewAppeal()),
				new AdminDashboardResponse.Today(dashboardQuery.signups(midnight),
						artwork == null ? null : artwork.uploads(), sessions, generates),
				styles,
				abuse,
				season(now),
				List.copyOf(unavailable));
	}

	/** 조각 하나를 받는다. 응답하지 않으면 빈 값으로 두고 이름을 적는다 */
	private static <T> T part(String name, TreeSet<String> unavailable, Supplier<T> fetch, T empty) {
		try {
			return fetch.get();
		} catch (RuntimeException failure) {
			log.warn("대시보드 조각이 응답하지 않아 칸을 비운다 source={} error={}", name, failure.toString());
			unavailable.add(name);
			return empty;
		}
	}

	/**
	 * 판정 근거를 문장으로 만든다.
	 *
	 * <p>측정되지 않은 값은 <b>빼고 쓴다.</b> 「골드 통과율 0%」로 적으면 아직 골드 쌍을 만나지
	 * 못한 사람이 전부 틀린 사람으로 보인다.
	 */
	private static AdminDashboardResponse.Suspect suspect(AdminUserQuery.Row row) {
		StringBuilder reason = new StringBuilder();
		// 조각이 빠진 숫자는 문장에서 뺀다 — 0 으로 적으면 사실이 아니다
		reason.append(row.works() == null ? "작품 수 확인 불가" : "작품 " + row.works() + "개");
		reason.append(row.votes() == null ? ", 투표 수 확인 불가" : ", 투표 " + String.format("%,d", row.votes()) + "회");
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
