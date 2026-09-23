package com.ssafy.aicc.studio.service;

/** 생성 홀드를 정산하기 전에 사용자 지갑의 토큰 소각 영수증을 검증한다. */
public interface StudioBurnVerifier {
	/** @return 아직 블록에 포함되지 않았으면 false, 영수증이 잘못됐으면 예외 */
	boolean verify(String walletAddress, String txHash, int holdAmount);
}
