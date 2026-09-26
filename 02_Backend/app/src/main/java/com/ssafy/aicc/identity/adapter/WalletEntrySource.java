package com.ssafy.aicc.identity.adapter;

import java.util.Set;

import com.ssafy.aicc.common.composition.WalletEntrySlice;

/**
 * 토큰 내역 한 조각의 출처(결정 #37 §2.1). 같은 프로세스 구현과 원격 구현이 있고, 설정이 어느 쪽을 쓸지 고른다.
 *
 * <p>응답하지 않으면 예외를 던진다 — 조립기가 그 조각을 빼고 보여 줄지 503 을 낼지 정한다.
 */
interface WalletEntrySource {

	/** 이 조각이 가진 사유. 필터가 걸리면 그 사유의 주인에게서만 행을 받는다 */
	Set<String> reasons();

	/** @param reason null 이거나 {@link #reasons()} 중 하나 */
	WalletEntrySlice fetch(long userId, String walletAddress, String reason, int limit);
}
