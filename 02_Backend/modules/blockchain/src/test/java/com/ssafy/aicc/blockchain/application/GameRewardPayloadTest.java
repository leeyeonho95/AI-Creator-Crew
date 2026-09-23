package com.ssafy.aicc.blockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 안목 게임 보상 payload.
 *
 * <p>Docker 없이 도는 순수 단위 테스트다. 여기서 지키는 것은 하나다 —
 * <b>금액이 멱등성 해시에 들어간다.</b> 빠지면 같은 세트를 다른 금액으로 다시 요청해도
 * 「이미 처리됨」으로 조용히 통과한다.
 */
class GameRewardPayloadTest {

	private static final String WALLET = "0xAbCdeF0123456789aBcDEf0123456789AbCdEf01";

	@Test
	void putsTheAmountInTheCanonicalPayload() {
		GameRewardPayload payload = GameRewardPayload.create(7L, WALLET, 9);

		assertThat(payload.canonicalPayload())
				.isEqualTo("GAME_REWARD|v1|7|" + WALLET.toLowerCase() + "|9");
		assertThat(payload.requestId()).isEqualTo("reward:game:7");
	}

	/** 난이도별 2·5·9 T. 금액만 다른 두 요청의 해시가 같으면 안 된다. */
	@Test
	void givesADifferentHashForADifferentAmount() {
		String two = GameRewardPayload.create(7L, WALLET, 2).payloadHash();
		String five = GameRewardPayload.create(7L, WALLET, 5).payloadHash();
		String nine = GameRewardPayload.create(7L, WALLET, 9).payloadHash();

		assertThat(two).isNotEqualTo(five).isNotEqualTo(nine);
		assertThat(five).isNotEqualTo(nine);
	}

	/** 같은 입력이면 언제 만들어도 같아야 한다. 아니면 재요청이 전부 충돌로 보인다. */
	@Test
	void isStableForTheSameInput() {
		assertThat(GameRewardPayload.create(7L, WALLET, 5).payloadHash())
				.isEqualTo(GameRewardPayload.create(7L, WALLET, 5).payloadHash());
	}

	/** 주소는 대소문자만 다를 수 있다. 같은 지갑이 다른 요청으로 갈라지면 두 번 지급된다. */
	@Test
	void normalizesTheWalletAddressToLowercase() {
		assertThat(GameRewardPayload.create(7L, WALLET, 5).walletAddress())
				.isEqualTo(WALLET.toLowerCase());
		assertThat(GameRewardPayload.create(7L, WALLET.toLowerCase(), 5).payloadHash())
				.isEqualTo(GameRewardPayload.create(7L, WALLET.toUpperCase().replace("0X", "0x"), 5)
						.payloadHash());
	}

	/** 세션 보상과 섞이면 안 된다. 체인에서 다른 함수이고 재사용 장부도 각각이다. */
	@Test
	void doesNotCollideWithASessionRewardForTheSameClaimId() {
		assertThat(GameRewardPayload.create(7L, WALLET, 2).requestId())
				.isNotEqualTo(SessionRewardPayload.create(7L, WALLET, 2).requestId());
		assertThat(GameRewardPayload.create(7L, WALLET, 2).payloadHash())
				.isNotEqualTo(SessionRewardPayload.create(7L, WALLET, 2).payloadHash());
	}

	@Test
	void rejectsAmountsOutsideTheAllowedRange() {
		assertThatThrownBy(() -> GameRewardPayload.create(7L, WALLET, 0))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> GameRewardPayload.create(7L, WALLET, -1))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() ->
				GameRewardPayload.create(7L, WALLET, GameRewardPayload.MAX_AMOUNT_TOKENS + 1))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsAnInvalidWalletAddress() {
		assertThatThrownBy(() -> GameRewardPayload.create(7L, "not-an-address", 5))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> GameRewardPayload.create(7L, null, 5))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsANonPositiveClaimId() {
		assertThatThrownBy(() -> GameRewardPayload.create(0L, WALLET, 5))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
