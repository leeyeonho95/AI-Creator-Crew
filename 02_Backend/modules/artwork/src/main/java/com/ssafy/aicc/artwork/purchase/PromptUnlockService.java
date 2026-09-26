package com.ssafy.aicc.artwork.purchase;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.chain.ArtworkBlockchainClient;
import com.ssafy.aicc.artwork.service.PromptUnlockLookup;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 프롬프트 열람권 구매를 서버에 남긴다.
 *
 * <h2>왜 필요한가 (2026-09-23)</h2>
 *
 * <p><b>구매는 서버를 거치지 않는다.</b> 사용자가 {@code PaidUnlock.purchase} 를 직접 부르고
 * 토큰이 창작자에게 바로 간다. 그래서 서버에는 흔적이 없었고 둘이 깨져 있었다.
 *
 * <ol>
 *   <li><b>사고도 프롬프트를 못 봤다.</b> {@code ArtworkCatalogService} 가 {@code FOR_SALE} 이면
 *       누구에게나 본문 없이 내려줬다 — 돈만 나가고 아무것도 못 받았다
 *   <li><b>토큰 내역에 안 떴다.</b> 조인할 표가 없었다
 * </ol>
 *
 * <h2>체인을 매번 묻지 않는다</h2>
 *
 * <p>작품 상세마다 RPC 를 타면 화면이 체인 응답 속도에 묶인다. <b>구매를 보고할 때 한 번만</b>
 * {@code hasAccess} 로 확인하고 {@code prompt_unlocks} 에 적는다. 이후 조회는 그 표만 본다.
 *
 * <p><b>Artwork 소유다(결정 #36).</b> 프롬프트를 보여 줄지 정하는 쪽이 Artwork 라 구매 확인 기록({@code artwork.prompt_unlocks},
 * V50)도 여기 둔다. 확인은 Blockchain Service 에 묻고, 결과만 사본으로 남긴다.
 *
 * <p><b>체인이 정본이라는 것은 변하지 않는다.</b> 이 표는 사본이고, 넣기 전에 반드시 체인에
 * 물어본다. 우리 화면 밖에서 산 사람은 행이 없을 수 있는데 다시 「열람하기」를 누르면 그때
 * 확인해서 채워진다.
 */
@Service
public class PromptUnlockService implements PromptUnlockLookup {

	private static final Logger log = LoggerFactory.getLogger(PromptUnlockService.class);

	private final JdbcClient jdbc;
	private final ObjectProvider<ArtworkBlockchainClient> blockchainProvider;

	public PromptUnlockService(
			JdbcClient jdbc,
			ObjectProvider<ArtworkBlockchainClient> blockchainProvider
	) {
		this.jdbc = jdbc;
		this.blockchainProvider = blockchainProvider;
	}

	/**
	 * 샀다는 것을 체인에서 확인하고 기록한다.
	 *
	 * <p>이미 있으면 그대로 둔다 — 새로고침·재시도로 여러 번 들어와도 행은 하나다
	 * ({@code ux_prompt_unlocks_buyer_artwork}).
	 *
	 * <p><b>트랜잭션을 열지 않는다.</b> 확인은 Blockchain Service 원격 호출이라 연결·응답 대기가
	 * 수 초 걸릴 수 있다. 그동안 DB 커넥션을 붙잡으면 느린 체인 하나가 app 전체의 커넥션 풀을
	 * 말린다. 쓰기는 {@code ON CONFLICT DO NOTHING} 한 문장이라 트랜잭션이 지켜 줄 것이 없다.
	 *
	 * @param txHash 구매 영수증. 없어도 된다 — 확인은 {@code hasAccess} 가 한다
	 */
	public void record(long buyerId, long artworkId, String txHash) {
		String wallet = walletOf(buyerId);
		if (wallet == null) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "지갑이 연결돼 있지 않습니다.");
		}

		if (!hasAccessOnChain(artworkId, wallet)) {
			/* **아직 안 샀거나 블록에 안 실렸다.** 둘을 가르지 않는다 — 화면은 어느 쪽이든
			   「잠시 후 다시」가 답이고, 여기서 낙관적으로 적으면 안 산 사람이 본문을 본다 */
			throw new BusinessException(CommonErrorCode.CONFLICT, "구매가 아직 확인되지 않았습니다.");
		}

		Row row = sale(artworkId);
		if (row == null) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "없는 작품입니다.");
		}
		if (row.creatorId() == buyerId) {
			// 주인은 원래 자기 프롬프트를 본다. 행을 만들면 내역에 +와 -가 같이 뜬다
			return;
		}

		int inserted = jdbc.sql("""
				INSERT INTO prompt_unlocks (artwork_id, buyer_id, seller_id, price, tx_hash)
				VALUES (:artworkId, :buyerId, :sellerId, :price, :txHash)
				ON CONFLICT (buyer_id, artwork_id) DO NOTHING
				""")
				.param("artworkId", artworkId)
				.param("buyerId", buyerId)
				.param("sellerId", row.creatorId())
				.param("price", row.price())
				.param("txHash", txHash)
				.update();
		if (inserted == 0) {
			log.debug("이미 적힌 열람권이다 artworkId={} buyerId={}", artworkId, buyerId);
		}
	}

	/** 이 사람이 이 작품의 프롬프트를 볼 수 있나. 조회 경로가 쓴다 — <b>체인을 안 탄다</b> */
	@Override
	public boolean unlocked(long viewerId, long artworkId) {
		return Boolean.TRUE.equals(jdbc.sql(
						"SELECT EXISTS (SELECT 1 FROM prompt_unlocks"
								+ " WHERE buyer_id = :buyerId AND artwork_id = :artworkId)")
				.param("buyerId", viewerId)
				.param("artworkId", artworkId)
				.query(Boolean.class).single());
	}

	private boolean hasAccessOnChain(long artworkId, String wallet) {
		/* 체인 조회는 blockchain-service 가 한다. PaidUnlock 주소도 그쪽 설정에 있다 */
		ArtworkBlockchainClient blockchain = blockchainProvider.getIfAvailable();
		if (blockchain == null) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 구매를 확인할 수 없습니다.");
		}
		return blockchain.promptHasAccess(artworkId, wallet);
	}

	/** 구매자 지갑은 Artwork 의 회원 읽기 모델에서 읽는다(V50, Identity 이벤트로 채워진다) */
	private String walletOf(long userId) {
		return jdbc.sql("SELECT wallet_address FROM creator_profiles WHERE user_id = :id")
				.param("id", userId).query(String.class).optional().orElse(null);
	}

	private Row sale(long artworkId) {
		/* 프롬프트 설정은 `artwork_generation_metadata` 에 있다. `artworks` 가 아니다 */
		return jdbc.sql("""
				SELECT a.creator_id, m.prompt_price_raw
				  FROM artworks a
				  JOIN artwork_generation_metadata m ON m.artwork_id = a.id
				 WHERE a.id = :id AND m.prompt_visibility = 'FOR_SALE'
				""")
				.param("id", artworkId)
				.query((rs, n) -> new Row(rs.getLong("creator_id"), rs.getInt("prompt_price_raw")))
				.optional().orElse(null);
	}

	private record Row(long creatorId, int price) {
	}
}
