package com.ssafy.aicc.identity.application;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.repository.UserRepository;

@Service
public class CurrentUserQueryService {

	private final UserRepository userRepository;

	public CurrentUserQueryService(UserRepository userRepository) {
		this.userRepository = userRepository;
	}

	@Transactional(readOnly = true)
	public CurrentUserResult findActiveUser(Long userId) {
		User user = userRepository.findById(userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
		if (user.getStatus() != UserStatus.ACTIVE) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
		return toResult(user);
	}

	/**
	 * 상태와 무관하게 사용자 한 명을 읽는다. 없으면 비어 있다.
	 *
	 * <p>{@link #findActiveUser} 와 달리 정지·탈퇴 사용자도 돌려준다. 판단은 부른 쪽이 한다 —
	 * 예를 들어 작품 등록은 창작자의 지갑만 보고 계정 상태는 보지 않는다.
	 *
	 * <p>다른 기능이 {@code UserRepository} 대신 이걸 쓴다. 필드는 Identity 내부 조회 API
	 * ({@code GET /internal/v1/users/{userId}}) 의 응답과 같다
	 * ({@code features/identity/msa-identity-service.md} §6.1).
	 */
	@Transactional(readOnly = true)
	public Optional<CurrentUserResult> findUser(long userId) {
		return userRepository.findById(userId).map(CurrentUserQueryService::toResult);
	}

	private static CurrentUserResult toResult(User user) {
		return new CurrentUserResult(
				user.getId(),
				user.getNickname(),
				user.handleOrDefault(),
				user.getRole(),
				user.getStatus(),
				user.getWalletAddress()
		);
	}
}
