package com.ssafy.aicc.admin.adapter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.service.AdminSources;
import com.ssafy.aicc.admin.service.AdminUserQuery;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUser;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUserPage;
import com.ssafy.aicc.common.composition.AdminFragments.CreatorWorks;
import com.ssafy.aicc.common.composition.AdminFragments.VoterStats;
import com.ssafy.aicc.identity.domain.UserSanctionStatus;

/**
 * 관리자 회원 목록을 조각에서 조립한다(결정 #37 §3.1). 바탕 목록은 Identity, 작품 수는 Artwork, 투표·골드 통과는 Evaluation 이
 * 준다. 통계는 목록에 오른 사람만 모아 한 번에 묻는다.
 */
@Component
class ComposedAdminUserQuery implements AdminUserQuery {

	private static final Logger log = LoggerFactory.getLogger(ComposedAdminUserQuery.class);

	/** handle 이 비어 있는 옛 행은 {@code u<id>} 로 보인다. Identity 의 표시 규칙과 같아야 제재 경로가 다시 찾는다 */
	private static final String HANDLE = "COALESCE(account.handle, 'u' || account.user_id)";

	private final AdminSources sources;
	private final JdbcClient jdbc;

	ComposedAdminUserQuery(AdminSources sources, JdbcClient jdbc) {
		this.sources = sources;
		this.jdbc = jdbc;
	}

	/** Identity 조각이 받는 검색어 길이. 넘으면 맞는 사람이 없으니 옛 SQL 처럼 빈 목록이다(모드마다 답이 갈리지 않게 여기서 거른다) */
	private static final int MAX_KEYWORD = 100;

	@Override
	public Listing find(String keyword, Filter filter, int limit) {
		if (keyword != null && keyword.length() > MAX_KEYWORD) {
			return new Listing(List.of(), 0, List.of());
		}
		return enrich(sources.users(keyword, statusOf(filter), limit));
	}

	/**
	 * 제재가 걸린 사람들. <b>제재가 없는 사람은 넣지 않는다</b> — 화면의 {@code AbuseSuspect.status} 가 REVIEW·REWARD_BLOCKED·
	 * SUSPENDED 셋뿐이라 「아직 정상인데 의심스러운 사람」을 표현할 칸이 없다.
	 */
	@Override
	public Listing findSanctioned(int limit) {
		return enrich(sources.sanctioned(limit));
	}

	@Override
	public Optional<Listing> findOne(long userId) {
		return sources.user(userId).map(user -> enrich(new AdminUserPage(List.of(user), 1)));
	}

	/**
	 * handle 로 사용자를 찾는다. 사용자 읽기 모델(app 소유)로 찾고, 대소문자를 무시한다 — {@code uk_users_handle} 이
	 * {@code lower(handle)} 로 걸려 있다. 목록이 내려보낸 {@code u12} 같은 대체 handle 도 다시 받는다.
	 */
	@Override
	public Optional<Long> findUserIdByHandle(String handle) {
		if (handle == null || handle.isBlank()) {
			return Optional.empty();
		}
		return jdbc.sql("SELECT account.user_id FROM user_profiles account WHERE lower(" + HANDLE + ") = lower(:handle)")
				.param("handle", handle.trim()).query(Long.class).optional();
	}

	private Listing enrich(AdminUserPage page) {
		List<Long> ids = page.items().stream().map(AdminUser::userId).toList();
		TreeSet<String> unavailable = new TreeSet<>();
		Map<Long, CreatorWorks> works = fetch(ids, sources::works, CreatorWorks::userId, "ARTWORK", unavailable);
		Map<Long, VoterStats> votes = fetch(ids, sources::voters, VoterStats::userId, "EVALUATION", unavailable);
		List<Row> rows = page.items().stream().map(user -> {
			CreatorWorks work = works.get(user.userId());
			VoterStats vote = votes.get(user.userId());
			// 조각이 빠졌으면 null — 0 으로 지어내지 않는다. 받았는데 기록이 없으면 0 이다
			return new Row(user.handle(), user.nickname(), user.joinedAt(),
					unavailable.contains("ARTWORK") ? null : work == null ? 0L : work.works(),
					unavailable.contains("EVALUATION") ? null : vote == null ? 0L : vote.votes(),
					vote == null ? null : passRate(vote.goldTotal(), vote.goldPassed()),
					vote == null ? null : seconds(vote.avgResponseMs()),
					UserSanctionStatus.valueOf(user.status()), user.note());
		}).toList();
		return new Listing(rows, page.total(), List.copyOf(unavailable));
	}

	private static <T> Map<Long, T> fetch(List<Long> ids, Function<List<Long>, List<T>> source,
			Function<T, Long> key, String name, TreeSet<String> unavailable) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		try {
			return source.apply(ids).stream().collect(Collectors.toMap(key, Function.identity(), (a, b) -> a));
		} catch (RuntimeException failure) {
			log.warn("관리자 회원 통계 조각이 응답하지 않아 칸을 비운다 source={} error={}", name, failure.toString());
			unavailable.add(name);
			return Map.of();
		}
	}

	private static String statusOf(Filter filter) {
		return switch (filter) {
			case ALL -> null;
			case REVIEW -> "REVIEW";
			case BLOCKED -> "REWARD_BLOCKED";
			case SUSPENDED -> "SUSPENDED";
		};
	}

	/** 골드 쌍을 만난 적이 없으면 null 이다. 0 은 「전부 틀렸다」는 뜻이라 쓸 수 없다 */
	private static Double passRate(long total, long passed) {
		return total == 0 ? null : BigDecimal.valueOf(passed)
				.divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
				.doubleValue();
	}

	private static Double seconds(Double millis) {
		return millis == null ? null
				: BigDecimal.valueOf(millis).divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP).doubleValue();
	}
}
