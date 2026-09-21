package com.ssafy.aicc.identity.service;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.evaluation.rating.RatingTier;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 내 프로필 한 건(프론트 SC-24).
 *
 * <p><b>여러 모듈을 조립하므로 modules 가 아니라 app 에 둔다.</b> 사용자·작품·평가·체인을
 * 한 화면에 모으는데, 도메인 모듈끼리는 Gradle 의존이 막혀 있다.
 * {@code WalletLinkOrchestrationService} 가 같은 이유로 같은 자리에 있다.
 */
@Service
public class MyProfileService {

	private static final Logger log = LoggerFactory.getLogger(MyProfileService.class);

	/** 한 점씩 넘겨 보는 자리라 많이 필요하지 않다. 격자인 공개 프로필과 다르다. */
	private static final int RECENT_WORKS = 6;

	/** Rating 은 1/1000 단위로 저장된다. 화면은 점수 단위로 읽는다. */
	private static final long MILLI_PER_POINT = 1_000L;

	/** CrewToken 은 18 decimals 다(`CrewToken.sol`). */
	private static final BigInteger ONE_TOKEN = BigInteger.TEN.pow(18);

	private final CurrentUserQueryService currentUserQueryService;
	private final MyProfileQuery profileQuery;
	private final ArtworkImageUrlResolver imageUrlResolver;
	/**
	 * <b>둘 다 조건부 빈이다.</b> {@code BlockchainClientConfiguration} 이
	 * {@code @ConditionalOnProperty(aicc.blockchain.enabled=true)} 라, 체인을 끈 환경에서는
	 * {@code BlockchainProperties} 조차 없다. 필수로 받으면 그 환경의 컨텍스트가 통째로 못 뜬다 —
	 * 실제로 {@code PlayFinishApiTests} 가 그 설정으로 돌다가 9건이 죽었다.
	 */
	private final ObjectProvider<BlockchainProperties> blockchainPropertiesProvider;
	private final ObjectProvider<ChainRpcClient> chainRpcClientProvider;

	public MyProfileService(
			CurrentUserQueryService currentUserQueryService,
			MyProfileQuery profileQuery,
			ArtworkImageUrlResolver imageUrlResolver,
			ObjectProvider<BlockchainProperties> blockchainPropertiesProvider,
			ObjectProvider<ChainRpcClient> chainRpcClientProvider
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.profileQuery = profileQuery;
		this.imageUrlResolver = imageUrlResolver;
		this.blockchainPropertiesProvider = blockchainPropertiesProvider;
		this.chainRpcClientProvider = chainRpcClientProvider;
	}

	@Transactional(readOnly = true)
	public MyProfileView get(long userId) {
		CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
		MyProfileQuery.Activity activity = profileQuery.activity(userId);

		List<MyProfileView.StyleStanding> standings = profileQuery.standings(userId).stream()
				.map(MyProfileService::toStanding)
				.toList();

		List<MyProfileView.RecentWork> recentWorks = profileQuery.recentWorks(userId, RECENT_WORKS).stream()
				.map(work -> new MyProfileView.RecentWork(
						String.valueOf(work.artworkId()),
						imageUrlResolver.resolve(work.objectKey()),
						work.styleId()))
				.toList();

		return new MyProfileView(
				handleOf(userId),
				user.nickname(),
				// users 에 컬럼이 없다. 스키마가 nullable 이라 null 이 정상이다.
				null,
				topTier(standings),
				tokenBalance(user),
				standings,
				new MyProfileView.Activity(
						activity.comparedPairs(),
						activity.works(),
						// 멘토링 테이블이 없다. 화면이 칸을 요구하므로 0 으로 채운다.
						0L,
						activity.joinedAt()),
				recentWorks);
	}

	/**
	 * `users` 에 handle 컬럼이 없다.
	 *
	 * <p>명세의 `handle` 은 <b>자체 가입의 로그인 아이디</b>이고(`POST /api/auth/signup` 본문)
	 * 그 가입 흐름 자체가 미확정이라 채울 값이 없다. 닉네임을 쓰면 한글·공백이 섞여
	 * {@code /u/:handle} 주소가 지저분해지고, 닉네임을 바꾸는 순간 링크가 깨진다.
	 *
	 * <p>그래서 URL 에 안전하고 바뀌지 않는 id 로 만든다. 나중에 컬럼이 생기면
	 * <b>값만 바뀌고 응답 모양은 그대로다</b> — 프론트 계약이 안 깨진다.
	 */
	private static String handleOf(long userId) {
		return "u" + userId;
	}

	private static MyProfileView.StyleStanding toStanding(MyProfileQuery.Standing standing) {
		long score = standing.scoreMilli() / MILLI_PER_POINT;
		return new MyProfileView.StyleStanding(
				standing.styleId(),
				RatingTier.ofMilli(standing.scoreMilli()).name(),
				score,
				standing.rank(),
				standing.total(),
				// Snapshot 기능(커밋 8) 전까지는 비교 대상이 없다. MyRanking 도 같다.
				null,
				standing.works());
	}

	/** 가장 높은 티어. 자격 스타일이 하나도 없으면 null 이다. */
	private static String topTier(List<MyProfileView.StyleStanding> standings) {
		return standings.stream()
				.max(Comparator.comparingLong(MyProfileView.StyleStanding::score))
				.map(MyProfileView.StyleStanding::tier)
				.orElse(null);
	}

	/**
	 * 온체인 잔액. <b>실패해도 프로필은 떠야 한다.</b>
	 *
	 * <p>{@code ChainTokenBalanceAdapter} 는 같은 실패를 503 으로 올린다. 그쪽은 생성 비용을
	 * 막는 유료 게이트라 「모른다」로 뭉개면 장애 동안 무제한 생성이 열리기 때문이고, 옳다.
	 * 여기는 <b>표시용</b>이다. 체인이 흔들린다고 내 프로필 화면 전체가 오류로 바뀌면 안 된다.
	 *
	 * <p>그래서 실패는 0 으로 내보내고 로그에만 남긴다. 지갑 미연결·주소 미설정도 0 이다 —
	 * 화면에서는 셋이 같은 뜻이다(아직 받은 토큰이 없다).
	 */
	private long tokenBalance(CurrentUserResult user) {
		BlockchainProperties properties = blockchainPropertiesProvider.getIfAvailable();
		ChainRpcClient chainRpcClient = chainRpcClientProvider.getIfAvailable();
		if (properties == null || chainRpcClient == null
				|| user.walletAddress() == null || user.walletAddress().isBlank()) {
			// 체인을 안 쓰는 설정이거나 지갑 미연결이다. 화면에서는 둘 다 "아직 0" 이다.
			return 0L;
		}
		String tokenAddress = properties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			return 0L;
		}
		try {
			BigInteger raw = chainRpcClient.tokenBalanceOf(tokenAddress, user.walletAddress());
			// 사람이 세는 단위로 내린다. 버림이므로 0.9 T 는 0 이다.
			return raw.divide(ONE_TOKEN).longValueExact();
		} catch (RuntimeException exception) {
			log.warn("프로필 토큰 잔액 조회 실패 — 0 으로 표시합니다 userId={}", user.userId(), exception);
			return 0L;
		}
	}
}
