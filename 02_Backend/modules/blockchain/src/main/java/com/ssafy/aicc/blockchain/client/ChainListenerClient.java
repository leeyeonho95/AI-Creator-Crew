package com.ssafy.aicc.blockchain.client;

public interface ChainListenerClient {

	ListenerSubmissionResponse claimAccruedReward(AccruedRewardRequest request);

	ListenerSubmissionResponse claimSessionReward(SessionRewardRequest request);

	ListenerSubmissionResponse claimGameReward(GameRewardRequest request);

	ListenerSubmissionResponse registerWork(WorkRegistrationRequest request);

	/** 멘토링 예치금을 멘토에게 넘긴다. 답변이 확정된 뒤에만 부른다. */
	ListenerSubmissionResponse releaseMentoring(MentoringReleaseRequest request);

	/** 기한이 지난 예치를 멘티에게 돌려준다. 때가 안 됐으면 컨트랙트가 막는다. */
	ListenerSubmissionResponse refundMentoring(MentoringRefundRequest request);
}
