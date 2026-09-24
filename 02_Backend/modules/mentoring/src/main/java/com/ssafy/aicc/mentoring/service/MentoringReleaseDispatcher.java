package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;

/** 답변 후 예치금 지급 의도를 전달한다. null 해시는 아직 지급 결과가 확정되지 않았음을 뜻한다. */
public interface MentoringReleaseDispatcher {
	String release(long threadId, BigInteger escrowRequestId);
}
