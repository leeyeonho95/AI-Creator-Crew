package com.ssafy.aicc.identity.adapter;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;

import com.ssafy.aicc.artwork.purchase.ArtworkWalletEntriesQuery;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.composition.WalletEntrySlice.Entry;
import com.ssafy.aicc.composition.CompositionCalls;
import com.ssafy.aicc.composition.CompositionRemoteClients;
import com.ssafy.aicc.evaluation.internal.EvaluationWalletEntriesQuery;
import com.ssafy.aicc.mentoring.adapter.MentoringWalletEntriesQuery;
import com.ssafy.aicc.studio.internal.StudioWalletEntriesQuery;

/**
 * 토큰 내역 조각 출처(결정 #37 §2.1). Evaluation·Studio·Artwork 몫은 {@code aicc.composition.remote.enabled} 에 따라 같은 프로세스
 * 조회나 내부 API 를 쓴다. 멘토링도 같다(6단계 정책 2 — Mentoring 서비스 소유). 가입 보상은 늘 Blockchain Service 다.
 */
@Configuration
class WalletEntrySourceConfiguration {

	/** `AccruedRewardPayload.SIGNUP_REWARD_AMOUNT`. 숫자가 갈리면 화면과 체인이 다른 말을 한다 */
	static final int SIGNUP_REWARD = 40;

	private static final ParameterizedTypeReference<ApiResponse<WalletEntrySlice>> SLICE =
			new ParameterizedTypeReference<>() {};

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
	WalletEntrySource localMentoringWalletEntries(MentoringWalletEntriesQuery query) {
		return source(MentoringWalletEntriesQuery.REASONS, (userId, wallet, reason, limit) -> query.find(userId, reason, limit));
	}

	/**
	 * 가입 보상. Blockchain Service 의 {@code reward:accrued:<지갑>} 요청이 <b>확정된 것만</b> 넣는다 — 요청 중이거나 실패한 것을
	 * 적으면 받지도 않은 토큰이 화면에 뜬다. 원격 모드가 꺼진 개발 환경에서는 줄이 없다(체인을 안 쓰니 사실이다).
	 */
	@Bean
	WalletEntrySource signupWalletEntries(ObjectProvider<BlockchainRemoteClient> blockchainProvider) {
		return source(Set.of("SIGNUP"), (userId, wallet, reason, limit) -> {
			BlockchainRemoteClient blockchain = blockchainProvider.getIfAvailable();
			Optional<RequestSnapshot> found = blockchain == null || wallet == null ? Optional.empty()
					: blockchain.request("reward:accrued:" + wallet.toLowerCase(Locale.ROOT));
			if (found.isEmpty() || !"CONFIRMED".equals(found.get().status())) {
				return new WalletEntrySlice(List.of(), 0L, 0L, 0L, limit);
			}
			RequestSnapshot snapshot = found.get();
			if (!"ACCRUED_REWARD".equals(snapshot.type()) || !wallet.equalsIgnoreCase(snapshot.referenceId())
					|| snapshot.completedAt() == null || snapshot.txHash() == null) {
				throw new IllegalStateException("Blockchain Service returned an invalid signup reward");
			}
			Entry entry = new Entry("signup-" + wallet, "SIGNUP", SIGNUP_REWARD, snapshot.completedAt().toInstant(),
					snapshot.txHash(), snapshot.requestId());
			return new WalletEntrySlice(List.of(entry), SIGNUP_REWARD, 0L, 1L, limit);
		});
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
	WalletEntrySource localEvaluationWalletEntries(EvaluationWalletEntriesQuery query) {
		return source(EvaluationWalletEntriesQuery.REASONS, (userId, wallet, reason, limit) -> query.find(userId, reason, limit));
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
	WalletEntrySource localStudioWalletEntries(StudioWalletEntriesQuery query) {
		return source(Set.of(StudioWalletEntriesQuery.REASON), (userId, wallet, reason, limit) -> query.find(userId, limit));
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
	WalletEntrySource localArtworkWalletEntries(ArtworkWalletEntriesQuery query) {
		return source(ArtworkWalletEntriesQuery.REASONS, (userId, wallet, reason, limit) -> query.find(userId, reason, limit));
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "true")
	WalletEntrySource remoteEvaluationWalletEntries(CompositionRemoteClients clients) {
		return remote(clients.evaluation(), "evaluation-wallet-entries", EvaluationWalletEntriesQuery.REASONS);
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "true")
	WalletEntrySource remoteStudioWalletEntries(CompositionRemoteClients clients) {
		return remote(clients.studio(), "studio-wallet-entries", Set.of(StudioWalletEntriesQuery.REASON));
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "true")
	WalletEntrySource remoteArtworkWalletEntries(CompositionRemoteClients clients) {
		return remote(clients.artwork(), "artwork-wallet-entries", ArtworkWalletEntriesQuery.REASONS);
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "true")
	WalletEntrySource remoteMentoringWalletEntries(CompositionRemoteClients clients) {
		return remote(clients.mentoring(), "mentoring-wallet-entries", MentoringWalletEntriesQuery.REASONS);
	}

	private static WalletEntrySource remote(RestClient client, String path, Set<String> reasons) {
		String base = "/internal/v1/users/{userId}/" + path + "?limit={limit}";
		return source(reasons, (userId, wallet, reason, limit) -> reason == null
				? CompositionCalls.get(client, base, SLICE, userId, limit)
				: CompositionCalls.get(client, base + "&reason={reason}", SLICE, userId, limit, reason));
	}

	private static WalletEntrySource source(Set<String> reasons, Fetch fetch) {
		return new WalletEntrySource() {
			@Override
			public Set<String> reasons() {
				return reasons;
			}

			@Override
			public WalletEntrySlice fetch(long userId, String walletAddress, String reason, int limit) {
				return fetch.fetch(userId, walletAddress, reason, limit);
			}
		};
	}

	@FunctionalInterface
	private interface Fetch {
		WalletEntrySlice fetch(long userId, String walletAddress, String reason, int limit);
	}
}
