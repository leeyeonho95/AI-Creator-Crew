package com.ssafy.aicc.identity.adapter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.common.composition.WalletEntrySlice;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.service.MyWalletQuery;

/**
 * 토큰 내역을 거래의 주인 서비스가 준 조각에서 조립한다(결정 #37, {@code msa-composition-api.md} §2). app 은 다른 서비스의 표를
 * SQL 로 읽지 않는다.
 *
 * <h2>페이지</h2>
 *
 * <p>{@code window = page × size} 로 각 조각에서 정렬 순서로 앞 {@code window} 개를 받아 합치고, 같은 순서로 다시 세워
 * {@code [(page-1)×size, page×size)} 를 자른다. 전체 앞 {@code window} 개는 반드시 각 조각의 앞 {@code window} 개 안에 있으므로
 * 빠짐없이 정확하다. {@code window} 는 {@link WalletEntrySlice#MAX_LIMIT} 까지다.
 *
 * <h2>합계</h2>
 *
 * <p>{@code earned}·{@code spent} 는 <b>필터와 무관하게</b> 모든 조각의 합이다 — 화면 위쪽 「받은 것 / 쓴 것」은 요약이라 필터를
 * 따라 움직이면 「생성만 골랐더니 받은 토큰이 0」이 된다. 그래서 필터가 걸려도 모든 조각에 묻는다(사유가 다른 조각에는 행 하나만 달라고
 * 한다). {@code total} 은 필터를 따른다.
 *
 * <h2>한 조각이 응답하지 않을 때</h2>
 *
 * <p>필터가 걸린 사유의 주인이 응답하지 않으면 503 이다(보여 줄 것이 없다). 그 밖의 조각은 빼고 보여 주고
 * {@link Result#unavailable()} 에 사유를 적는다. 투표·게임 해시 배치 조회가 실패하면 해시만 비우고 {@code CHAIN_HASH} 를 적는다.
 *
 * <h2>거래 해시</h2>
 *
 * <p>투표·게임은 Blockchain Service 의 확인된 보상 해시 배치 조회를 청구 번호로 찾는다({@code reward:session|game:<claimId>}).
 * 생성·멘토링·열람권은 주인 서비스가 컬럼에 가진 해시를 준다. 아직 없으면 null 이고 화면이 「체인 기록 없음」이라고 적는 것이 맞다.
 */
@Component
class ComposedMyWalletQuery implements MyWalletQuery {

	private static final Logger log = LoggerFactory.getLogger(ComposedMyWalletQuery.class);

	private final List<WalletEntrySource> sources;
	private final ObjectProvider<BlockchainRemoteClient> blockchainProvider;

	ComposedMyWalletQuery(List<WalletEntrySource> sources, ObjectProvider<BlockchainRemoteClient> blockchainProvider) {
		this.sources = sources;
		this.blockchainProvider = blockchainProvider;
	}

	@Override
	public Result load(long userId, String walletAddress, String reason, int page, int size) {
		long window = (long) page * size;
		if (window > WalletEntrySlice.MAX_LIMIT) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST,
					"토큰 내역은 최근 " + WalletEntrySlice.MAX_LIMIT + "줄까지 페이지로 볼 수 있습니다.");
		}
		List<WalletEntrySlice.Entry> merged = new ArrayList<>();
		TreeSet<String> unavailable = new TreeSet<>();
		long earned = 0;
		long spent = 0;
		long total = 0;
		for (WalletEntrySource source : sources) {
			boolean listed = reason == null || source.reasons().contains(reason);
			WalletEntrySlice slice;
			try {
				slice = source.fetch(userId, walletAddress, listed ? reason : null, listed ? (int) window : 1);
			} catch (RuntimeException failure) {
				if (reason != null && listed) {
					throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
							"지금은 이 내역을 불러올 수 없습니다.");
				}
				log.warn("토큰 내역 조각이 응답하지 않아 빼고 보여 준다 reasons={} error={}", source.reasons(), failure.toString());
				unavailable.addAll(source.reasons());
				continue;
			}
			earned += slice.earned();
			spent += slice.spent();
			if (listed) {
				total += slice.total();
				merged.addAll(slice.entries());
			}
		}
		merged.sort(WalletEntrySlice.ORDER);
		int from = (int) Math.min(merged.size(), window - size);
		List<WalletEntrySlice.Entry> pageRows = merged.subList(from, (int) Math.min(merged.size(), window));
		Map<String, String> hashes = rewardHashes(pageRows, unavailable);
		List<Entry> entries = pageRows.stream()
				.map(row -> new Entry(row.id(), row.reason(), row.amount(), row.at(),
						row.txHash() != null || row.requestId() == null ? row.txHash() : hashes.get(row.requestId())))
				.toList();
		return new Result(entries, new Totals(earned, spent, total), List.copyOf(unavailable));
	}

	private Map<String, String> rewardHashes(List<WalletEntrySlice.Entry> rows, TreeSet<String> unavailable) {
		BlockchainRemoteClient blockchain = blockchainProvider.getIfAvailable();
		List<String> requestIds = rows.stream().map(WalletEntrySlice.Entry::requestId)
				.filter(id -> id != null && (id.startsWith("reward:session:") || id.startsWith("reward:game:")))
				.distinct().toList();
		if (blockchain == null || requestIds.isEmpty()) {
			return Map.of();
		}
		try {
			return blockchain.confirmedRewardHashes(requestIds);
		} catch (RuntimeException failure) {
			log.warn("보상 거래 해시를 가져오지 못해 해시만 비운다 error={}", failure.toString());
			unavailable.add("CHAIN_HASH");
			return Map.of();
		}
	}
}
