package com.ssafy.aicc.admin.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.admin.dto.AdminUserListResponse;
import com.ssafy.aicc.admin.dto.AdminUserResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 관리자 유저 조회(SC-31).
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

	public AdminUserService(AdminUserQuery userQuery) {
		this.userQuery = userQuery;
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
