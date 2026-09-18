package com.ssafy.aicc.evaluation.application;

/** 세션·게임 보상에서 공유하는 온체인 멱등키 발급 경계다. */
public interface RewardClaimIdGenerator {

	long next();
}
