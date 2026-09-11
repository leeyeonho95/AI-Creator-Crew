package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.application.IdentityProvisioningResult;
import com.ssafy.aicc.identity.application.IdentityProvisioningService;
import com.ssafy.aicc.identity.domain.AuthIdentity;
import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.repository.AuthIdentityRepository;
import com.ssafy.aicc.identity.repository.UserRepository;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class IdentityProvisioningIntegrationTests {

	@Autowired
	private IdentityProvisioningService provisioningService;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private AuthIdentityRepository authIdentityRepository;

	@AfterEach
	void cleanDatabase() {
		authIdentityRepository.deleteAllInBatch();
		userRepository.deleteAllInBatch();
	}

	@Test
	void createsUserOnFirstLoginAndFindsSameUserOnNextLogin() {
		AuthenticatedExternalIdentity identity = ssafyIdentity("ssafy-user-1");

		IdentityProvisioningResult created = provisioningService.findOrCreate(identity, "첫 사용자");
		IdentityProvisioningResult existing = provisioningService.findOrCreate(identity, null);

		assertThat(created.newlyCreated()).isTrue();
		assertThat(existing.newlyCreated()).isFalse();
		assertThat(existing.userId()).isEqualTo(created.userId());
		assertThat(userRepository.count()).isOne();
		assertThat(authIdentityRepository.count()).isOne();
		AuthIdentity savedIdentity = authIdentityRepository
				.findByProviderAndProviderUserId(AuthProvider.SSAFY, "ssafy-user-1")
				.orElseThrow();
		assertThat(savedIdentity.getLastLoginAt()).isNotNull();
	}

	@Test
	void createsOnlyOneUserDuringConcurrentFirstLogin() throws Exception {
		int concurrentRequests = 8;
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(concurrentRequests);
		try {
			List<CompletableFuture<IdentityProvisioningResult>> requests = java.util.stream.IntStream
					.range(0, concurrentRequests)
					.mapToObj(index -> CompletableFuture.supplyAsync(() -> {
						await(start);
						return provisioningService.findOrCreate(
								ssafyIdentity("concurrent-ssafy-user"),
								"동시 사용자"
						);
					}, executor))
					.toList();

			start.countDown();
			List<IdentityProvisioningResult> results = requests.stream()
					.map(CompletableFuture::join)
					.toList();

			assertThat(results).extracting(IdentityProvisioningResult::userId).containsOnly(results.getFirst().userId());
			assertThat(results).filteredOn(IdentityProvisioningResult::newlyCreated).hasSize(1);
			assertThat(userRepository.count()).isOne();
			assertThat(authIdentityRepository.count()).isOne();
		} finally {
			executor.shutdown();
			assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
	}

	@Test
	void reportsNicknameConflictForDifferentExternalIdentity() {
		provisioningService.findOrCreate(ssafyIdentity("first-ssafy-user"), "같은닉네임");

		assertThatThrownBy(() -> provisioningService.findOrCreate(
				ssafyIdentity("second-ssafy-user"), "같은닉네임"))
				.isInstanceOfSatisfying(BusinessException.class, exception ->
						assertThat(exception.errorCode()).isEqualTo(IdentityErrorCode.NICKNAME_ALREADY_EXISTS));
	}

	private AuthenticatedExternalIdentity ssafyIdentity(String providerUserId) {
		return new AuthenticatedExternalIdentity(
				AuthProvider.SSAFY,
				providerUserId,
				providerUserId + "@ssafy.com"
		);
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Concurrent login test was interrupted", exception);
		}
	}
}
