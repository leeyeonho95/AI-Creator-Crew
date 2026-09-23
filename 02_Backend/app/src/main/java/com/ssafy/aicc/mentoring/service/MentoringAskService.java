package com.ssafy.aicc.mentoring.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.repository.MentoringThreadRepository;

/**
 * 멘토링 요청 보내기(SC-20). <b>예치가 확인된 뒤에만 요청이 선다.</b>
 *
 * <p><b>왜 서버가 예치를 대신 못 하나.</b> {@code MentoringEscrow.request()} 는
 * {@code _pull(msg.sender, price)} 로 호출자의 토큰을 끌어간다. 릴레이어가 부르면 릴레이어
 * 돈이 나간다 — 멘티가 직접 서명해야 한다. 그래서 화면이 두 번 서명하고
 * ({@code approve} → {@code request}) 그 영수증을 여기로 가져온다.
 *
 * <p><b>영수증 없이 세우지 않는다.</b> 토큰이 안 들어왔는데 요청이 서면 멘토가 공짜로
 * 일하게 된다. 반대로 예치는 됐는데 요청이 안 서면 돈만 잠긴다 — 그래서 확인에 실패하면
 * 아무것도 만들지 않고, 사용자는 같은 해시로 다시 부를 수 있다.
 *
 * <p><b>금액·화풍·기한을 우리가 정하지 않는다.</b> 전부 이벤트에서 읽는다. 컨트랙트가
 * 호출 시점의 멘토 설정으로 잠갔고, 실제로 잠긴 값이 그것이기 때문이다. 우리
 * {@code users.mentor_price} 는 표시용 캐시라 어긋나 있을 수 있다.
 */
@Service
public class MentoringAskService {

	private final MentoringThreadRepository threadRepository;
	private final CurrentUserQueryService currentUserQueryService;
	private final MentoringReceiptVerifier receiptVerifier;
	private final MentoringAskTransaction transaction;
	private final Clock clock;

	public MentoringAskService(
			MentoringThreadRepository threadRepository,
			CurrentUserQueryService currentUserQueryService,
			MentoringReceiptVerifier receiptVerifier,
			MentoringAskTransaction transaction,
			Clock clock
	) {
		this.threadRepository = threadRepository;
		this.currentUserQueryService = currentUserQueryService;
		this.receiptVerifier = receiptVerifier;
		this.transaction = transaction;
		this.clock = clock;
	}

	public MentoringThread ask(long askerId, long mentorId, Long artworkId, String question, String txHash) {
		if (askerId == mentorId) {
			// 컨트랙트도 SelfRequest 로 막는다. 여기서 먼저 걸러 RPC 를 낭비하지 않는다
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "자신에게는 요청할 수 없습니다.");
		}
		if (txHash == null || !txHash.matches("^0x[0-9a-fA-F]{64}$")) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "예치 거래 해시가 올바르지 않습니다.");
		}
		String canonicalTxHash = txHash.toLowerCase(Locale.ROOT);

		/* 같은 영수증으로 두 요청을 세울 수 없다. 화면이 재시도하는 자리라 이미 선 것이
		   있으면 그걸 그대로 돌려준다 - 두 번째를 오류로 만들면 이미 예치된 돈을 두고
		   사용자가 실패 화면을 보게 된다 */
		Optional<MentoringThread> already = threadRepository.findByEscrowTxHash(canonicalTxHash);
		if (already.isPresent()) {
			MentoringThread thread = already.get();
			if (!thread.isAsker(askerId)) {
				throw new BusinessException(CommonErrorCode.CONFLICT, "이미 사용된 영수증입니다.");
			}
			return thread;
		}

		CurrentUserResult asker = currentUserQueryService.findActiveUser(askerId);
		CurrentUserResult mentor = currentUserQueryService.findActiveUser(mentorId);
		requireWallet(asker, "지갑이 연결돼 있지 않습니다.");
		requireWallet(mentor, "멘토의 지갑이 연결돼 있지 않습니다.");

		MentoringReceiptVerifier.EscrowEvidence escrowed =
				receiptVerifier.verifyEscrow(asker.walletAddress(), mentor.walletAddress(), txHash);

		Instant now = clock.instant();
		try {
			return transaction.create(
					askerId, mentorId, asker.walletAddress(), mentor.walletAddress(),
					artworkId, question, canonicalTxHash,
					escrowed.requestId(), escrowed.styleId(), escrowed.price(), now);
		} catch (DataIntegrityViolationException exception) {
			return threadRepository.findByEscrowRequestId(escrowed.requestId())
					.filter(existing -> existing.isAsker(askerId))
					.orElseThrow(() -> exception);
		}
	}

	private static void requireWallet(CurrentUserResult user, String message) {
		if (user.walletAddress() == null || user.walletAddress().isBlank()) {
			throw new BusinessException(CommonErrorCode.CONFLICT, message);
		}
	}

}
