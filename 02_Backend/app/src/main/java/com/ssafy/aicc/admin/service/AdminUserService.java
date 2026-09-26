package com.ssafy.aicc.admin.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.admin.dto.AdminUserListResponse;
import com.ssafy.aicc.admin.dto.AdminUserResponse;
import com.ssafy.aicc.admin.dto.SanctionRequest;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.error.IdentityErrorCode;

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
	private final IdentitySanctions sanctions;

	public AdminUserService(
			AdminUserQuery userQuery,
			IdentitySanctions sanctions
	) {
		this.userQuery = userQuery;
		this.sanctions = sanctions;
	}

	// 트랜잭션을 걸지 않는다. 조각을 주인 서비스에서 받는다(결정 #37) — HTTP 를 기다리며 DB 연결을 붙잡지 않는다
	public AdminUserListResponse list(String keyword, String filter) {
		AdminUserQuery.Listing listing = userQuery.find(keyword, parse(filter), PAGE_SIZE);
		List<AdminUserResponse> items = listing.rows().stream()
				.map(row -> AdminUserResponse.from(row, listing.unavailable()))
				.toList();
		return new AdminUserListResponse(items, listing.total(), listing.unavailable());
	}

	/**
	 * 제재 단계를 정한다.
	 *
	 * <p>판정과 집행은 Identity 가 한다(결정 #35) — {@code SUSPENDED} 는 계정을 정지하고 {@code NORMAL} 은 복구하며,
	 * {@code REWARD_BLOCKED}·{@code SUSPENDED} 는 Evaluation 이 보상을 보내기 전에 묻는 보상 자격 판정에서 막힌다(결정 #33).
	 *
	 * <p>응답으로 방금 처리한 한 명을 돌려준다 - 화면이 그걸로 목록의 한 줄을 갈아 끼운다
	 * ({@code AdminArtworkReviewService.decide} 와 같은 모양이다).
	 */
	// 트랜잭션을 걸지 않는다. 판정은 Identity 가 한 트랜잭션으로 하고(원격일 수 있다), 여기는 응답만 조립한다
	public AdminUserResponse sanction(long adminId, String handle, SanctionRequest request) {
		long userId = userQuery.findUserIdByHandle(handle)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		if (userId == adminId) {
			// Identity 도 막지만 원격 호출 전에 끊는다
			throw new BusinessException(IdentityErrorCode.SELF_SANCTION_FORBIDDEN);
		}

		// 제재 정책은 Identity 소유다(결정 #35). 판정 기록과 계정 상태 변경(정지·복구)을 Identity 가 한 번에 한다
		sanctions.apply(userId, request.status(), request.note(), adminId);

		// 목록의 한 줄은 여러 도메인을 모은 조회다(결정 #37). 상태 칸은 Identity 가 바로 답한다
		return userQuery.findOne(userId)
				.map(one -> AdminUserResponse.from(one.rows().getFirst(), one.unavailable()))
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
