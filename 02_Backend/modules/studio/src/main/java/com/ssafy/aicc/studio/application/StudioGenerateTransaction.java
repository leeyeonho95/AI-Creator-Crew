package com.ssafy.aicc.studio.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.domain.StudioModel;
import com.ssafy.aicc.studio.error.InsufficientTokenDetails;
import com.ssafy.aicc.studio.error.StudioErrorCode;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;
import com.ssafy.aicc.studio.repository.StudioModelRepository;

/**
 * `generate` 의 DB 부분. {@link StudioGenerateService} 와 나눈 이유는 큐 발행이 커밋 뒤라야
 * 하기 때문이다 — 커밋 전에 발행하면 롤백된 잡을 GPU가 태운다.
 */
@Component
class StudioGenerateTransaction {

	/**
	 * 서버 데드라인. 프론트 폴링 상한(120초, `useGenerate.ts` 고정)보다 <b>반드시</b> 짧아야 한다.
	 * 서버 실패가 먼저 도착해야 「시간이 너무 오래 걸립니다」 문구가 정상 경로에서 안 뜬다
	 * (설계 문서 6절).
	 */
	static final Duration DEADLINE = Duration.ofSeconds(90);

	/**
	 * 홀드 만료(설계 문서 6절). settle 이 붙기 전까지 성공한 잡의 홀드를 푸는 유일한 길이다.
	 * 이게 없으면 생성에 성공할 때마다 가용 잔액이 영구히 줄어 사용자가 곧 잠긴다.
	 */
	static final Duration HOLD_TTL = Duration.ofMinutes(30);

	private final StudioModelRepository modelRepository;
	private final StudioGenerateJobRepository jobRepository;
	private final TokenBalancePort tokenBalancePort;

	StudioGenerateTransaction(
			StudioModelRepository modelRepository,
			StudioGenerateJobRepository jobRepository,
			TokenBalancePort tokenBalancePort
	) {
		this.modelRepository = modelRepository;
		this.jobRepository = jobRepository;
		this.tokenBalancePort = tokenBalancePort;
	}

	/**
	 * @param availableAfterHold 홀드를 반영한 가용 잔액. 잔액을 모르면 0이다
	 */
	record QueuedJob(StudioGenerateJob job, long availableAfterHold) {
	}

	@Transactional
	QueuedJob queue(StudioGenerateCommand command, Instant now) {
		StudioModel model = activeModel(command.modelId());
		requireSupportedOption(model, command);

		// 잔액 확인부터 INSERT 까지를 사용자 단위로 직렬화한다. 두 탭에서 동시에 누르면
		// 둘 다 서로의 미커밋 홀드를 못 보고 통과해 잔액보다 많이 살 수 있다.
		jobRepository.lockUserForGeneration(command.userId());

		int price = model.getPriceToken();
		long available = requireAffordable(command.userId(), price, now);

		UUID requestId = UUID.randomUUID();
		StudioGenerateJob job = StudioGenerateJob.queue(
				requestId,
				command.userId(),
				model.getId(),
				command.prompt(),
				command.negative(),
				command.aspect(),
				command.resolution(),
				command.seed(),
				outputKey(command.userId(), requestId),
				price,
				now.plus(DEADLINE),
				now);
		jobRepository.save(job);
		// 홀드가 방금 늘었으므로 응답에 실을 잔액도 그만큼 뺀다. 다시 조회하지 않는다.
		// 잔액을 모르는 경우(-1)는 0으로 내보낸다 - 프론트 계약이 null을 못 받는다.
		long availableAfterHold = available < 0 ? 0 : Math.max(0, available - price);
		return new QueuedJob(job, availableAfterHold);
	}

	/** 큐에 넣지 못했다. 잡을 실패로 내려 홀드를 함께 푼다. */
	@Transactional
	void abandon(UUID requestId, String errorCode, String message, Instant now) {
		jobRepository.lockByRequestId(requestId)
				.filter(job -> !job.getStatus().isTerminal())
				.ifPresent(job -> job.fail(errorCode, message, now));
	}

	/**
	 * 비활성 모델도 없는 것과 같게 다룬다. 화면 목록에 없는 id 로 요청이 와도 존재 여부를
	 * 알려 줄 이유가 없다.
	 */
	private StudioModel activeModel(String modelId) {
		Optional<StudioModel> model = modelId == null ? Optional.empty() : modelRepository.findById(modelId);
		return model.filter(StudioModel::isActive)
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "고를 수 없는 모델입니다."));
	}

	/**
	 * 모델이 지원하지 않는 조합을 홀드 전에 끊는다.
	 *
	 * <p>V11의 CHECK는 「프론트가 파싱할 수 있는 값인가」만 본다. 모델이 실제로 지원하는지는
	 * 별개이고, AI 서버의 {@code resolve()} 는 그런 조합에 예외를 던진다. <b>환불 경로가 없으므로
	 * 토큰을 잡기 전에 막아야 한다.</b>
	 */
	private void requireSupportedOption(StudioModel model, StudioGenerateCommand command) {
		boolean aspectSupported = java.util.Arrays.asList(model.getAspects()).contains(command.aspect());
		boolean resolutionSupported = java.util.Arrays.asList(model.getResolutions()).contains(command.resolution());
		if (!aspectSupported || !resolutionSupported) {
			// VALIDATION_FAILED 여야 화면에 「설정을 다시 확인해주세요」가 뜬다(설계 문서 8절).
			throw new BusinessException(
					CommonErrorCode.VALIDATION_FAILED, "이 모델이 지원하지 않는 설정입니다.");
		}
	}

	/**
	 * @return 홀드 전 가용 잔액. 잔액을 모르면 -1이다 — 0과 구분해야 한다
	 */
	private long requireAffordable(long userId, int price, Instant now) {
		OptionalLong balance = tokenBalancePort.balanceOf(userId);
		if (balance.isEmpty()) {
			// 체인 미연동이거나 지갑이 없다. 로컬에서 화면을 붙일 수 있어야 하므로 막지 않는다.
			// RPC 장애는 여기로 오지 않는다 - 어댑터가 503으로 올린다.
			return -1;
		}
		long available = balance.getAsLong() - jobRepository.sumActiveHolds(userId, now.minus(HOLD_TTL));
		if (available < price) {
			throw new BusinessException(
					StudioErrorCode.INSUFFICIENT_TOKEN,
					new InsufficientTokenDetails(price, Math.max(0, available)));
		}
		return available;
	}

	/**
	 * 기존 업로드 규약 {@code works/{creatorId}/{uuid}.{ext}} 와 같은 모양이다. AI 서버는
	 * {@code works/} 로 시작하지 않는 키를 거부한다 — 큐 메시지가 버킷 아무 데나 쓰지 못하게 하는
	 * 서버측 검증이다.
	 */
	private static String outputKey(long creatorId, UUID requestId) {
		return "works/%d/%s.png".formatted(creatorId, requestId);
	}
}
