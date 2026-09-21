package com.ssafy.aicc.token.dto;

import java.time.Instant;

import com.ssafy.aicc.studio.application.TokenBalanceView;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * `GET /api/tokens/balance` 의 응답(`02_Backend/docs/api-specification.md` §4.7 —
 * 「잔액, provider, 기준 시각」).
 *
 * <p><b>{@code null} 과 0을 구분한다.</b> 0은 「없다」이고 {@code null} 은 「모른다」다.
 * 화면이 갈라 그린다 — 지갑 미연결과 잔액 0은 사용자가 할 일이 서로 다르다.
 */
public record TokenBalanceResponse(
		@Schema(description = "온체인 잔액. 모르면 null", example = "12")
		Long balance,

		@Schema(description = "생성 중 잡아둔 합계", example = "3")
		long held,

		@Schema(description = "홀드를 뺀 가용 잔액. balance 가 null 이면 null", example = "9")
		Long available,

		@Schema(description = "잔액의 출처. chain | none", example = "chain")
		String provider,

		@Schema(description = "조회 시각")
		Instant asOf
) {

	private static final String PROVIDER_CHAIN = "chain";
	private static final String PROVIDER_NONE = "none";

	public static TokenBalanceResponse from(TokenBalanceView view) {
		boolean known = view.balance().isPresent();
		return new TokenBalanceResponse(
				known ? view.balance().getAsLong() : null,
				view.held(),
				known ? view.available().getAsLong() : null,
				known ? PROVIDER_CHAIN : PROVIDER_NONE,
				view.asOf());
	}
}
