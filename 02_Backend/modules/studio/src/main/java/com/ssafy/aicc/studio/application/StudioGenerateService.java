package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.time.Instant;
import java.util.OptionalLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.studio.application.StudioGenerateTransaction.QueuedJob;
import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 생성 요청을 받아 토큰을 잡고 큐에 넣는다(설계 문서 1절 ①).
 *
 * <p>{@code @Transactional} 을 붙이지 않는다. 큐 발행은 DB 커밋 뒤라야 하기 때문이다.
 * {@code VotePickService}·{@code PlayFinishService} 와 같은 갈래다.
 *
 * <p><b>차감은 생성 뒤에 한다.</b> 먼저 태우면 실패했을 때 돌려줄 방법이 없다 —
 * `CrewToken` 의 발행 경로는 보상 3종뿐이고 전부 소진 가드가 걸려 있어 환불용 역발행이
 * 불가능하다(설계 문서 1절).
 */
@Service
public class StudioGenerateService {

	private static final Logger log = LoggerFactory.getLogger(StudioGenerateService.class);

	/**
	 * 워커에게 무작위 seed를 맡긴다. 실제로 쓴 값이 결과에 담겨 오고, 그 값을 넣으면 재현된다.
	 *
	 * <p>화면이 시드를 주면 그 값을 그대로 보낸다 — 「같은 시드로 다시 뽑기」가 그 경로다.
	 */
	private static final long RANDOM_SEED = -1L;

	/**
	 * 한글이 하나라도 있으면 옮긴다.
	 *
	 * <p>영어로 쓴 사람을 LLM 에 보내 몇 초를 더 쓰게 할 이유가 없다. 섞어 쓴 경우
	 * (「watercolor 로 그린 고양이」)는 옮기는 쪽이 맞다 — SDXL 은 한글 토큰을 못 읽는다.
	 */
	private static final java.util.regex.Pattern HANGUL =
			java.util.regex.Pattern.compile("[가-힣ㄱ-ㅎㅏ-ㅣ]");

	private final StudioGenerateTransaction transaction;
	private final GpuJobPublisher publisher;
	/** 기준 그림 id 를 저장 키로 바꾼다. 남의 작품이면 빈 값이 온다 */
	private final BaseImageKeyPort baseImageKeys;
	private final PromptTranslationPort translator;
	private final TokenBalancePort tokenBalancePort;
	private final Clock clock;

	public StudioGenerateService(
			StudioGenerateTransaction transaction,
			GpuJobPublisher publisher,
			BaseImageKeyPort baseImageKeys,
			PromptTranslationPort translator,
			TokenBalancePort tokenBalancePort,
			Clock clock
	) {
		this.transaction = transaction;
		this.publisher = publisher;
		this.baseImageKeys = baseImageKeys;
		this.translator = translator;
		this.tokenBalancePort = tokenBalancePort;
		this.clock = clock;
	}

	public StudioGenerateResult generate(StudioGenerateCommand command) {
		Instant now = clock.instant();
		// **토큰을 잡기 전에 옮긴다.** 홀드 뒤에 하면 번역이 실패했을 때 잡을 되돌려야 하고,
		// 그 사이 사용자는 잔액이 줄었다 늘었다 하는 것을 본다.
		StudioGenerateCommand translated = translate(command);
		// External balance lookup must finish before the DB transaction takes the user lock.
		OptionalLong balance = tokenBalancePort.balanceOf(command.userId());
		QueuedJob queued = transaction.queue(translated, now, balance);
		StudioGenerateJob job = queued.job();

		try {
			publisher.publishGenerate(new GpuJobPublisher.GenerateJobMessage(
					job.getRequestId().toString(),
					job.getOutputKey(),
					job.getDeadlineAt(),
					job.getPrompt(),
					job.getNegative(),
					job.getModelId(),
					job.getAspect(),
					job.getResolution(),
					// 잡에 적힌 값이 정본이다. 화면이 안 줬으면 queue() 가 -1 을 넣어 뒀다.
					job.getSeed() == null ? RANDOM_SEED : job.getSeed(),
					/* **잡에 담지 않는다.** 기준 그림은 이 한 번의 발행에만 쓰이고 재시도
					   대상이 아니다 — 잡에 넣으면 컬럼과 마이그레이션이 따라붙는데
					   되살릴 값이 아니다. 남의 작품이면 여기서 빈 문자열이 된다 */
					baseImageKey(translated)));
		} catch (RuntimeException exception) {
			// 잡은 이미 커밋됐다. 그대로 두면 리퍼가 90초 뒤에나 홀드를 푼다.
			log.error("생성 작업 발행 실패 jobId={}", job.getRequestId(), exception);
			transaction.abandon(job.getRequestId(), "QUEUE_UNAVAILABLE", exception.getMessage(), clock.instant());
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 생성 요청을 받을 수 없습니다.");
		}

		return new StudioGenerateResult(
				job.getRequestId().toString(), job.getHoldAmount(), queued.availableAfterHold());
	}

	/**
	 * 한국어 프롬프트를 영어로 바꾼다. <b>SDXL 의 텍스트 인코더는 영어 전용이다.</b>
	 *
	 * <p>그대로 보내면 한글 토큰이 잡음이 되어 사용자가 쓴 것과 무관한 그림이 나온다.
	 * 실제로 그랬다 — 「딸기 먹는 귀여운 곰돌이」로 만든 그림을 CLIP 이
	 * 「인물·프로필 · 노인 · 어린이」로 읽었다.
	 *
	 * <p><b>못 옮기면 원문으로 보낸다.</b> 막지 않는 이유는 둘이다. 하나, 프롬프트가 영어인지
	 * 한국어인지는 우리가 정확히 못 가린다 — 고유명사나 이모지만 있는 입력도 있다. 둘,
	 * ollama 가 흔들릴 때 생성이 통째로 막히면 사용자는 아무것도 못 한다. 대신 <b>로그에는
	 * 남긴다</b> — 「그림이 이상하다」는 제보가 왔을 때 여기를 보면 된다.
	 */
	/**
	 * 기준 그림 id 를 저장 키로 바꾼다. <b>못 바꾸면 빈 문자열</b>이다.
	 *
	 * <p>거절하지 않는다 — 기준 그림은 부속이고, 없으면 그냥 새로 그리면 된다.
	 * 남의 작품 id·숫자가 아닌 값·지워진 작품이 전부 여기로 떨어진다.
	 */
	private String baseImageKey(StudioGenerateCommand command) {
		if (command.baseWorkId() == null || command.baseWorkId().isBlank()) {
			return "";
		}
		return baseImageKeys.objectKeyOf(command.baseWorkId(), command.userId()).orElse("");
	}

	private StudioGenerateCommand translate(StudioGenerateCommand command) {
		String prompt = command.prompt();
		if (prompt == null || !HANGUL.matcher(prompt).find()) {
			return command;
		}
		String english = translator.toEnglish(prompt).orElse(null);
		if (english == null) {
			log.warn("한국어 프롬프트를 옮기지 못해 원문으로 보냅니다 userId={}", command.userId());
			return command;
		}
		log.info("프롬프트를 옮겼습니다 userId={} \"{}\" -> \"{}\"",
				command.userId(), prompt, english);
		return new StudioGenerateCommand(
				command.userId(), command.modelId(), english, command.negative(),
				command.aspect(), command.resolution(), command.seed(), command.baseWorkId());
	}
}
