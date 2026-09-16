package com.ssafy.aicc.blockchain.application;

public interface AccruedRewardService {

	AccruedRewardResult requestSignupReward(Long userId, String walletAddress);
}
