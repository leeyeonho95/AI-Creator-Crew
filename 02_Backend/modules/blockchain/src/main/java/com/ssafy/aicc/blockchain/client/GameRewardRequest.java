package com.ssafy.aicc.blockchain.client;

/**
 * chain-listener의 안목 게임 세트 보상 요청({@code POST /ops/reward/game}).
 *
 * @param playerAddress 보상을 받을 EVM 지갑 주소
 * @param setId         Spring이 발급한 공용 reward claim ID
 * @param amount        <b>10진 토큰 수량 문자열</b>이다(예: {@code "9"}). listener가
 *                      {@code parseUnits(amount, 18)} 으로 wei 환산한다 — 숫자로 보내면
 *                      {@code VALIDATION_ERROR} 다
 */
public record GameRewardRequest(
		String playerAddress,
		long setId,
		String amount
) {
}
