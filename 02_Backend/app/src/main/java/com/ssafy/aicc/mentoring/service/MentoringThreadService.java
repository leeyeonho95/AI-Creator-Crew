package com.ssafy.aicc.mentoring.service;

import java.time.Clock;
import java.math.BigInteger;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.application.MentoringRequestedEventDecoder;
import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.ListenerSubmissionResponse;
import com.ssafy.aicc.blockchain.client.MentoringReleaseRequest;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

/**
 * 스레드 한 건에서 일어나는 일들(SC-21 · SC-22).
 *
 * <p><b>누가 무엇에 서명하는지가 이 파일의 골자다.</b>
 *
 * <pre>
 *   예치  request()   멘티가 서명      → 영수증을 서버가 확인 (MentoringAskService)
 *   거절  decline()   멘토가 서명      → 영수증을 서버가 확인 (여기)
 *   지급  release()   릴레이어가 서명   → 서버가 직접 부른다 (여기)
 *   반환  refund()    누구나           → 만료 배치가 Blockchain Service에 의도를 보낸다
 * </pre>
 *
 * <p>거절을 멘토가 서명해야 하는 이유는 컨트랙트가 {@code NotMentor} 로 막기 때문이다 —
 * 접근제어가 없으면 아무나 남의 요청을 취소시켜 멘토 수입을 막을 수 있다. 지급만 릴레이어인
 * 이유는 「답변이 실제로 등록됐는가」가 오프체인 사실이라 온체인에서 증명할 수 없어서다.
 */
@Service
public class MentoringThreadService {

	private static final Logger log = LoggerFactory.getLogger(MentoringThreadService.class);

	private final MentoringThreadRepository threadRepository;
	private final MentoringRequestedEventDecoder decoder;
	private final ObjectProvider<BlockchainProperties> propertiesProvider;
	private final ObjectProvider<ChainRpcClient> chainRpcClientProvider;
	private final ObjectProvider<ChainListenerClient> listenerClientProvider;
	private final ObjectProvider<BlockchainRemoteClient> remoteClientProvider;
	private final MentoringDeclineTransaction declineTransaction;
	private final ApplicationEventPublisher events;
	private final Clock clock;

	public MentoringThreadService(
			MentoringThreadRepository threadRepository,
			MentoringRequestedEventDecoder decoder,
			ObjectProvider<BlockchainProperties> propertiesProvider,
			ObjectProvider<ChainRpcClient> chainRpcClientProvider,
			ObjectProvider<ChainListenerClient> listenerClientProvider,
			ObjectProvider<BlockchainRemoteClient> remoteClientProvider,
			MentoringDeclineTransaction declineTransaction,
			ApplicationEventPublisher events,
			Clock clock
	) {
		this.threadRepository = threadRepository;
		this.decoder = decoder;
		this.propertiesProvider = propertiesProvider;
		this.chainRpcClientProvider = chainRpcClientProvider;
		this.listenerClientProvider = listenerClientProvider;
		this.remoteClientProvider = remoteClientProvider;
		this.declineTransaction = declineTransaction;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * 수락한다. 체인은 안 건드린다 — 토큰은 예치된 채로 있고, 넘어가는 것은 답변 때다.
	 */
	@Transactional
	public MentoringThread accept(long userId, long threadId) {
		MentoringThread thread = mineAsMentorForUpdate(userId, threadId);
		requirePending(thread);
		requireBeforeExpiry(thread);
		thread.accept(clock.instant());
		return thread;
	}

	/**
	 * 거절한다. <b>멘토가 서명한 {@code decline()} 영수증이 있어야 한다.</b>
	 *
	 * <p>확인 없이 적으면 돈은 아직 에스크로에 잠겨 있는데 화면은 「돌려받았다」고 말한다.
	 */
	public MentoringThread decline(long userId, long threadId, String txHash) {
		MentoringThread thread = mineAsMentor(userId, threadId);
		requirePending(thread);
		if (txHash == null || !txHash.matches("^0x[0-9a-fA-F]{64}$")) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "반환 거래 해시가 올바르지 않습니다.");
		}
		BigInteger requestId = thread.getEscrowRequestId();
		if (requestId == null) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"반환 영수증을 확인하지 못했습니다.");
		}

		if (!verifyDecline(requestId, txHash)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "반환 영수증을 확인하지 못했습니다.");
		}
		return declineTransaction.decline(userId, threadId, requestId, txHash);
	}

	/**
	 * 답변한다. 원격 Blockchain Service 모드에서는 DB 커밋 뒤 지급 의도를 보내고,
	 * 체인 영수증이 확정될 때 예치금이 멘토에게 넘어간다.
	 *
	 * <p>릴레이어 호출이 실패해도 답변은 남긴다 — 멘토가 쓴 글을 버리면 그 일을 다시 시켜야
	 * 한다. 돈은 {@code settle_tx_hash} 가 빈 채로 남고, 그건 <b>나중에 다시 밀어야 할 건</b>을
	 * 뜻한다. 반대로 답변을 막고 돈만 먼저 보내면 되돌릴 수 없다.
	 *
	 * <p>원격 모드에서는 빈 해시를 재검사한다. 로컬 listener 모드에는 이 배치가 없다.
	 */
	@Transactional
	public MentoringThread answer(long userId, long threadId, String text) {
		MentoringThread thread = mineAsMentorForUpdate(userId, threadId);
		if (thread.getStatus() != MentoringStatus.PENDING
				&& thread.getStatus() != MentoringStatus.ACCEPTED) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "답변할 수 있는 요청이 아닙니다.");
		}
		requireBeforeExpiry(thread);
		thread.answer(text, clock.instant(), release(thread));
		return thread;
	}

	/** 요청자가 남기는 평가. 답변이 있어야 한다. */
	@Transactional
	public MentoringThread rate(long userId, long threadId, boolean helpful) {
		MentoringThread thread = mineAsAsker(userId, threadId);
		if (thread.getStatus() != MentoringStatus.ANSWERED) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "아직 답변이 없습니다.");
		}
		thread.rate(helpful);
		return thread;
	}

	/** 공개 아카이브 전환 동의. <b>요청자만 바꾼다</b> — 자기 질문이 공개되는 일이다. */
	@Transactional
	public MentoringThread archive(long userId, long threadId, boolean archived) {
		MentoringThread thread = mineAsAsker(userId, threadId);
		thread.archive(archived);
		return thread;
	}

	@Transactional(readOnly = true)
	public MentoringThread read(long userId, long threadId) {
		MentoringThread thread = threadRepository.findById(threadId)
				.filter(found -> found.isAsker(userId) || found.isMentor(userId))
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "요청을 찾을 수 없습니다."));
		return thread;
	}

	// ── 체인 ────────────────────────────────────────────────

	/**
	 * 릴레이어에게 지급을 시킨다.
	 *
	 * @return 트랜잭션 해시. 실패하면 null 이고, 그건 「돈이 아직 안 넘어갔다」는 표시다
	 */
	private String release(MentoringThread thread) {
		if (remoteClientProvider.getIfAvailable() != null) {
			if (thread.getEscrowRequestId() == null) {
				log.warn("멘토링 {} 지급 의도를 보낼 예치 번호가 없습니다", thread.getId());
			} else {
				events.publishEvent(new MentoringAnsweredEvent(
						thread.getId(), thread.getEscrowRequestId()));
			}
			return null;
		}
		ChainListenerClient listener = listenerClientProvider.getIfAvailable();
		if (listener == null || thread.getEscrowRequestId() == null) {
			log.warn("멘토링 {} 지급을 건너뛴다 — 리스너 없음 또는 예치 번호 없음", thread.getId());
			return null;
		}
		try {
			ListenerSubmissionResponse response = listener.releaseMentoring(
					new MentoringReleaseRequest(thread.getEscrowRequestId().longValueExact()));
			return response.txHash();
		} catch (RuntimeException exception) {
			/* 답변은 남기고 돈만 나중에 민다. 여기서 던지면 멘토가 쓴 글이 통째로 날아가고
			   같은 일을 다시 시키게 된다 - 그게 더 나쁘다 */
			log.error("멘토링 {} 지급 실패. 답변은 남긴다", thread.getId(), exception);
			return null;
		}
	}

	private boolean verifyDecline(BigInteger requestId, String txHash) {
		BlockchainRemoteClient remote = remoteClientProvider.getIfAvailable();
		if (remote != null) {
			remote.verifyMentoringDecline(txHash, requestId.toString());
			return true;
		}
		BlockchainProperties properties = propertiesProvider.getIfAvailable();
		ChainRpcClient chainRpcClient = chainRpcClientProvider.getIfAvailable();
		if (properties == null || chainRpcClient == null
				|| properties.contracts().mentoringEscrowAddress() == null
				|| properties.contracts().mentoringEscrowAddress().isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 반환을 확인할 수 없습니다.");
		}
		Optional<com.ssafy.aicc.blockchain.client.RpcTransactionReceipt> receipt =
				chainRpcClient.getTransactionReceipt(txHash);
		if (receipt.isEmpty()) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "반환이 아직 확인되지 않았습니다.");
		}
		return decoder.isDeclined(
				receipt.get(),
				properties.contracts().mentoringEscrowAddress(),
				requestId);
	}

	// ── 거들기 ──────────────────────────────────────────────

	/** 남의 스레드는 <b>404</b> 다. 403 을 주면 그 번호가 존재한다는 사실이 새어 나간다. */
	private MentoringThread mineAsMentor(long userId, long threadId) {
		return threadRepository.findById(threadId)
				.filter(found -> found.isMentor(userId))
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "요청을 찾을 수 없습니다."));
	}

	private MentoringThread mineAsMentorForUpdate(long userId, long threadId) {
		return threadRepository.lockById(threadId)
				.filter(found -> found.isMentor(userId))
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "요청을 찾을 수 없습니다."));
	}

	private void requireBeforeExpiry(MentoringThread thread) {
		if (!clock.instant().isBefore(thread.getExpiresAt())) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "멘토링 요청 기한이 지났습니다.");
		}
	}

	private MentoringThread mineAsAsker(long userId, long threadId) {
		return threadRepository.findById(threadId)
				.filter(found -> found.isAsker(userId))
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "요청을 찾을 수 없습니다."));
	}

	private static void requirePending(MentoringThread thread) {
		if (thread.getStatus() != MentoringStatus.PENDING) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "이미 처리된 요청입니다.");
		}
	}
}
