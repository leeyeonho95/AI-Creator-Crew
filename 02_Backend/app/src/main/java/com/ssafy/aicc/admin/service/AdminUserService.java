package com.ssafy.aicc.admin.service;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.admin.domain.UserSanction;
import com.ssafy.aicc.admin.dto.AdminUserListResponse;
import com.ssafy.aicc.admin.dto.AdminUserResponse;
import com.ssafy.aicc.admin.dto.SanctionRequest;
import com.ssafy.aicc.admin.repository.UserSanctionRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 관리자 유저 조회·제재(SC-31).
 *
 * <p>이 화면은 <b>어뷰징을 가려내는 자리</b>다. 그래서 목록에 골드 스탠다드 통과율과 쌍당
 * 소요 시간을 같이 싣는다 - 작품 수와 투표 수만으로는 열심히 한 사람과 찍은 사람이 같아 보인다.
 *
 * <p><b>집계를 고치는 기능은 없다.</b> 컨트랙트에 그런 함수가 없으므로 API 에도 없어야 한다.
 * 제재는 앞으로를 막는 것이지 지난 레이팅을 되돌리는 것이 아니다.
 */
@Service
public class AdminUserService {

	/**
	 * 한 화면에 거는 최대 건수.
	 *
	 * <p>검색으로 좁히는 화면이라 페이지를 나누지 않는다. 검수 대기열과 같은 수를 쓴다 -
	 * 이보다 많이 내려도 사람이 훑지 못한다.
	 */
	private static final int PAGE_SIZE = 50;

	private final AdminUserQuery userQuery;
	private final UserSanctionRepository sanctions;
	private final UserSanctionSync accounts;

	public AdminUserService(
			AdminUserQuery userQuery,
			UserSanctionRepository sanctions,
			UserSanctionSync accounts
	) {
		this.userQuery = userQuery;
		this.sanctions = sanctions;
		this.accounts = accounts;
	}

	@Transactional(readOnly = true)
	public AdminUserListResponse list(String keyword, String filter) {
		AdminUserQuery.Filter parsed = parse(filter);
		List<AdminUserResponse> items = userQuery.find(keyword, parsed, PAGE_SIZE).stream()
				.map(AdminUserResponse::from)
				.toList();
		return new AdminUserListResponse(items, userQuery.count(keyword, parsed));
	}

	/**
	 * 제재 단계를 정한다.
	 *
	 * <p><b>이 메서드는 판정을 기록할 뿐 아무것도 막지 않는다.</b> 단계별 집행이 아직 없다 -
	 * {@code REWARD_BLOCKED} 를 보는 코드가 보상 경로에 한 줄도 없고, {@code SUSPENDED} 도
	 * {@code users.status} 를 건드리지 않으므로 로그인을 막지 못한다. 기록과 집행을 한 커밋에
	 * 섞지 않은 이유는 집행이 각각 다른 모듈의 결정이기 때문이다(보상은 evaluation,
	 * 로그인은 identity). 화면에 「제재 중」이 보이는데 실제로 막히지 않는다는 뜻이므로,
	 * 집행을 붙이기 전에는 운영자에게 이 사실을 알려야 한다.
	 *
	 * <p>응답으로 방금 처리한 한 명을 돌려준다 - 화면이 그걸로 목록의 한 줄을 갈아 끼운다
	 * ({@code AdminArtworkReviewService.decide} 와 같은 모양이다).
	 */
	@Transactional
	public AdminUserResponse sanction(long adminId, String handle, SanctionRequest request) {
		long userId = userQuery.findUserIdByHandle(handle)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

		sanctions.saveAndFlush(
				UserSanction.of(userId, request.status(), request.note(), adminId));
		// 정지는 계정 상태까지 바꿔야 실제로 막힌다. JWT 검증과 보상 어댑터가 둘 다
		// users.status 를 보기 때문이다. 해제는 정지를 푸는 것이지 탈퇴를 되살리지 않는다.
		accounts.apply(userId, request.status(), request.note(), Instant.now());

		// saveAndFlush 여야 한다. 아래는 JPA 가 아니라 raw SQL 이고, Hibernate 는 JPQL 앞에서만
		// 자동 flush 한다 - 그냥 save 하면 방금 넣은 판정을 이 조회가 못 본다.
		return userQuery.findOne(userId)
				.map(AdminUserResponse::from)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
	}

	/**
	 * 화면의 필터 칩을 읽는다. {@code AdminArtworkReviewService.parse} 와 같은 방식이다.
	 *
	 * <p>모르는 값을 조용히 전체로 떨어뜨리지 않는다 - 프론트가 오타를 내면 「전체가 나오는데
	 * 왜 필터가 안 먹지」로 헤매게 된다.
	 */
	private static AdminUserQuery.Filter parse(String filter) {
		if (filter == null || filter.isBlank()) {
			return AdminUserQuery.Filter.ALL;
		}
		try {
			return AdminUserQuery.Filter.valueOf(filter.trim().toUpperCase());
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "알 수 없는 필터입니다.");
		}
	}
}
