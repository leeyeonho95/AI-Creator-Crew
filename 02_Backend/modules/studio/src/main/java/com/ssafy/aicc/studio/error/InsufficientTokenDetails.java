package com.ssafy.aicc.studio.error;

import com.ssafy.aicc.common.error.ErrorDetails;

/**
 * `INSUFFICIENT_TOKEN` 의 details. 이 둘이 있어야 화면이 "토큰이 N개 모자랍니다"의 N을 만든다
 * (설계 문서 8절). 없으면 일반 문구만 뜬다.
 *
 * @param balance 가용 잔액이다. 온체인 balanceOf 에서 활성 홀드를 뺀 값이라 지갑에 보이는
 *                숫자보다 작을 수 있다
 */
public record InsufficientTokenDetails(int required, long balance) implements ErrorDetails {
}
