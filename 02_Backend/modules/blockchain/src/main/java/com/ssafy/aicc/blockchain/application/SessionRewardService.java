package com.ssafy.aicc.blockchain.application;

public interface SessionRewardService {

	SessionRewardResult request(long claimId, String walletAddress, int completedPairs);
}
