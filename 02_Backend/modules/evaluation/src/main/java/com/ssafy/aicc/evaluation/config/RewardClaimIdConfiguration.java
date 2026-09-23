package com.ssafy.aicc.evaluation.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import com.ssafy.aicc.evaluation.application.RewardClaimIdGenerator;
import com.ssafy.aicc.evaluation.repository.PlaySessionRepository;

@Configuration
class RewardClaimIdConfiguration {

	@Bean
	@Profile("!local")
	RewardClaimIdGenerator rewardClaimIdGenerator(PlaySessionRepository repository) {
		return repository::nextRewardClaimId;
	}

	@Bean
	@Profile("local")
	RewardClaimIdGenerator localRewardClaimIdGenerator(
			PlaySessionRepository repository,
			@Value("${aicc.blockchain.test.claim-id-min}") long claimIdMin,
			@Value("${aicc.blockchain.test.claim-id-max}") long claimIdMax
	) {
		if (claimIdMin <= 0 || claimIdMax < claimIdMin) {
			throw new IllegalStateException("Blockchain test claim ID range is invalid");
		}
		return () -> localClaimId(repository.nextRewardClaimId(), claimIdMin, claimIdMax);
	}

	private long localClaimId(long sequenceValue, long claimIdMin, long claimIdMax) {
		if (sequenceValue <= 0) {
			throw new IllegalStateException("Reward claim sequence must be positive");
		}
		final long claimId;
		try {
			claimId = Math.addExact(claimIdMin, sequenceValue - 1);
		} catch (ArithmeticException exception) {
			throw new IllegalStateException("Blockchain test claim ID range is exhausted", exception);
		}
		if (claimId > claimIdMax) {
			throw new IllegalStateException("Blockchain test claim ID range is exhausted");
		}
		return claimId;
	}
}
