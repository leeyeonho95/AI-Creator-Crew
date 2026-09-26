package com.ssafy.aicc.identity.domain;

/**
 * 어뷰징 판정 상태. 프론트 {@code AdminUserStatusSchema} 와 같은 목록이다(SC-31).
 *
 * <p>{@code users.status} 의 계정 생명주기와 <b>다른 축이다</b> - 그쪽은 가입·정지·탈퇴이고
 * 이쪽은 어뷰징 판정이다. 한 칸에 섞지 않는 이유는 V25 주석에 있다.
 */
public enum UserSanctionStatus {

	/** 제재 없음. {@code user_sanctions} 에 행이 없는 것과 같은 뜻이다. */
	NORMAL,

	/** 검토 대상. 지켜보는 단계이고 보상은 그대로 나간다. */
	REVIEW,

	/** 보상 차감 중. 투표는 할 수 있지만 토큰이 나가지 않는다. */
	REWARD_BLOCKED,

	/** 정지. */
	SUSPENDED
}
