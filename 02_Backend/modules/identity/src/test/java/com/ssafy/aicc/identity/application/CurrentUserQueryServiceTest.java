package com.ssafy.aicc.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class CurrentUserQueryServiceTest {

	@Mock
	private UserRepository userRepository;

	@Test
	void returnsCurrentActiveUser() {
		User user = User.create("도시산책", Instant.parse("2030-01-01T00:00:00Z"));
		when(userRepository.findById(1L)).thenReturn(Optional.of(user));
		CurrentUserQueryService service = new CurrentUserQueryService(userRepository);

		CurrentUserResult result = service.findActiveUser(1L);

		assertThat(result.nickname()).isEqualTo("도시산책");
		assertThat(result.role()).isEqualTo(user.getRole());
		assertThat(result.status()).isEqualTo(user.getStatus());
	}

	@Test
	void treatsMissingTokenSubjectUserAsUnauthenticated() {
		when(userRepository.findById(99L)).thenReturn(Optional.empty());
		CurrentUserQueryService service = new CurrentUserQueryService(userRepository);

		assertThatThrownBy(() -> service.findActiveUser(99L))
				.isInstanceOfSatisfying(BusinessException.class, exception ->
						assertThat(exception.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
	}
}
