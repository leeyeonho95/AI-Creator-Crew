package com.ssafy.aicc.studio.application;

/**
 * 사용자가 서명한 소각 트랜잭션을 확인한다.
 *
 * <p>개인키가 서버에 없으므로(CLAUDE.md 규칙 2) 서버가 대신 태울 수 없다. 사용자가
 * MetaMask 로 {@code CrewToken.spend()} 를 서명하고 화면이 해시를 보고하면, 여기서
 * 영수증을 읽어 <b>정말 그 사람이 그만큼 태웠는지</b>를 본다.
 */
public interface TokenSpendPort {

	/**
	 * @param requiredTokens 잡의 {@code hold_amount}. 사람이 세는 단위다 — 구현이 18 decimals 로 올린다
	 */
	Verdict verify(long userId, String txHash, int requiredTokens);

	enum Verdict {

		/** 영수증을 읽었고 조건을 다 만족한다. 홀드를 소비로 확정해도 된다. */
		CONFIRMED,

		/**
		 * 아직 영수증이 없다. <b>틀렸다는 뜻이 아니다.</b>
		 *
		 * <p>방금 보낸 트랜잭션은 블록에 들어가기 전이다. 이걸 거절로 다루면 정상 경로가
		 * 매번 실패한다 — 화면은 이 값을 받아 낙관적으로 넘어가고 나중에 확정된다.
		 */
		PENDING,

		/**
		 * 영수증이 실패였거나, 다른 컨트랙트였거나, 남의 소각이거나, 금액이 모자란다.
		 *
		 * <p>이유를 나누지 않는 이유는 <b>화면이 할 수 있는 일이 하나</b>이기 때문이다 —
		 * 다시 서명하는 것. 자세한 것은 서버 로그에 남긴다.
		 */
		REJECTED
	}
}
