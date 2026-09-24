package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;

/** 사용자 지갑에서 직접 서명한 멘토링 예치·거절 거래를 확인한다. */
public interface MentoringReceiptVerifier {
	EscrowEvidence verifyEscrow(String askerWallet, String mentorWallet, String txHash);

	/** 영수증이 아직 없거나 잘못된 경우 예외를 던진다. */
	void verifyDecline(BigInteger requestId, String txHash);

	record EscrowEvidence(BigInteger requestId, int styleId, int price) {
	}
}
