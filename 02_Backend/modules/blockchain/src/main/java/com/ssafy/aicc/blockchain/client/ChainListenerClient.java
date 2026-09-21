package com.ssafy.aicc.blockchain.client;

public interface ChainListenerClient {

	ListenerSubmissionResponse claimAccruedReward(AccruedRewardRequest request);

	ListenerSubmissionResponse claimSessionReward(SessionRewardRequest request);

	ListenerSubmissionResponse claimGameReward(GameRewardRequest request);

	ListenerSubmissionResponse registerWork(WorkRegistrationRequest request);
}
