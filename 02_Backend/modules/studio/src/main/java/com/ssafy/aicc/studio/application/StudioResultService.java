package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.studio.application.GeneratedArtworkPort.StoreGeneratedArtwork;
import com.ssafy.aicc.studio.application.GeneratedArtworkPort.StoredArtwork;
import com.ssafy.aicc.studio.application.StudioResultTransaction.JobSnapshot;

/**
 * `gpu_result_queue` 결과를 잡에 반영한다(설계 문서 3절 「결과 처리 트랜잭션」, MSA 5단계).
 *
 * <p>성공 회신은 두 걸음이다. 먼저 잡을 RESULT_RECEIVED 로 남기고, 그다음 Artwork 에 작품 등록을 부른 뒤 SUCCEEDED 로
 * 옮긴다. Studio DB 와 Artwork DB 를 한 트랜잭션으로 묶지 않으므로(상위 설계 §4.5) 등록이 실패해도 메시지를 잃지
 * 않는다 — {@link StudioResultRetryWorker} 가 같은 키로 다시 부른다. 키는 잡마다 고정된 출력 객체 키이고, Artwork 는
 * 같은 키로 이미 만든 작품이 있으면 그 번호를 준다.
 *
 * <p><b>멱등하다.</b> 같은 결과가 두 번 와도 이미 받았거나 끝난 잡은 건드리지 않는다. 워커는 실패를 재배달하지
 * 않지만 브로커 재시작이나 ack 유실로 같은 메시지가 다시 올 수 있다.
 *
 * <p>홀드는 성공 경로에서 <b>건드리지 않는다.</b> settle 이 올 때까지 잡힌 채로 둔다.
 */
@Service
public class StudioResultService {

	private static final Logger log = LoggerFactory.getLogger(StudioResultService.class);

	/** 워커가 데드라인을 보고 버린 것. 리퍼가 이미 처리했을 것이므로 조용히 넘긴다. */
	private static final String EXPIRED = "EXPIRED";

	/** 워커는 성공이라 했는데 객체가 없다. 우리가 붙이는 코드다. */
	private static final String STORAGE_MISSING = "STORAGE_MISSING";

	/** 작품 등록을 한도까지 다시 불러도 안 됐다. 홀드를 풀고 실패로 닫는다 */
	static final String REGISTRATION_FAILED = "ARTWORK_REGISTRATION_FAILED";

	/**
	 * 받은 곳이 바로 등록을 부르는 동안 재시도 worker 가 같은 잡을 집지 않게 첫 시도 시각을 이만큼 미룬다.
	 * Artwork 등록(객체 내려받기 포함)의 읽기 한도보다 길어야 한다.
	 */
	static final Duration IMMEDIATE_ATTEMPT_LEASE = Duration.ofMinutes(1);

	/** 등록 재시도 한도. 15초부터 두 배씩, 10분에서 멈춘다 — 12번이면 약 1시간 20분이다 */
	static final int MAX_REGISTRATION_ATTEMPTS = 12;
	private static final Duration FIRST_RETRY_DELAY = Duration.ofSeconds(15);
	private static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(10);

	/** 제목은 프롬프트에서 만든다. `artworks.title` 이 varchar(150) NOT NULL + 공백 금지다. */
	private static final int TITLE_LIMIT = 150;

	private final StudioResultTransaction transaction;
	private final GeneratedArtworkPort artworkPort;
	private final Clock clock;

	public StudioResultService(
			StudioResultTransaction transaction, GeneratedArtworkPort artworkPort, Clock clock) {
		this.transaction = transaction;
		this.artworkPort = artworkPort;
		this.clock = clock;
	}

	public void apply(GpuJobResult result) {
		Optional<JobSnapshot> found = transaction.find(result.jobId());
		if (found.isEmpty()) {
			// 우리가 보낸 적 없는 jobId. 배포 불일치이거나 남의 큐를 읽고 있다.
			log.warn("모르는 생성 작업의 결과를 받았습니다 jobId={}", result.jobId());
			return;
		}
		if (found.get().terminal()) {
			return;
		}

		if (!result.success()) {
			if (EXPIRED.equals(result.errorCode())) {
				log.info("데드라인이 지나 워커가 버린 작업 jobId={}", result.jobId());
			}
			transaction.fail(result.jobId(), result.errorCode(), result.message(), clock.instant());
			return;
		}

		if (result.objectKey() != null && !result.objectKey().equals(found.get().outputKey())) {
			// 워커가 준 키보다 우리가 정한 키를 믿는다. 큐 메시지의 키를 그대로 쓰면 버킷 아무 데나 가리키게 만들 수 있다.
			log.warn("워커가 다른 키를 돌려줬습니다 expected={} actual={}", found.get().outputKey(), result.objectKey());
		}
		// 받아 둔 뒤에는 리퍼가 이 잡을 내리지 않는다. 예전처럼 등록하는 동안 데드라인이 지나 주인 없는 작품이 남는 일이 없다
		Optional<JobSnapshot> received = transaction.receive(
				result.jobId(), result, clock.instant().plus(IMMEDIATE_ATTEMPT_LEASE));
		received.ifPresent(this::register);
	}

	/**
	 * 받아 둔 잡의 작품을 등록한다. 결과를 받은 곳과 재시도 worker 가 부른다.
	 *
	 * <p>객체가 없으면 다시 불러도 같으므로 실패로 닫는다. 그 밖의 실패(Artwork 장애·시간 초과·5xx)는 다음 시도로
	 * 미룬다.
	 */
	void register(JobSnapshot job) {
		StoredArtwork stored;
		try {
			// 객체를 읽는 것이 설계 문서 3절의 headObject 검증을 겸한다. 못 읽으면 없는 것이다.
			stored = artworkPort.store(new StoreGeneratedArtwork(
					job.userId(),
					job.outputKey(),
					title(job.prompt()),
					job.prompt(),
					job.modelId(),
					job.seed() == null ? null : job.seed().toString(),
					job.width() == null ? 0 : job.width(),
					job.height() == null ? 0 : job.height()));
		} catch (GeneratedObjectMissingException exception) {
			log.warn("성공 회신인데 생성물이 없습니다 jobId={}", job.requestId(), exception);
			transaction.fail(job.requestId(), STORAGE_MISSING, exception.getMessage(), clock.instant());
			return;
		} catch (RuntimeException exception) {
			Duration delay = retryDelay(job.resultAttempts() + 1);
			boolean closed = transaction.postpone(job.requestId(), String.valueOf(exception.getMessage()),
					clock.instant(), MAX_REGISTRATION_ATTEMPTS, delay);
			if (closed) {
				log.error("작품 등록을 {}번 시도해도 안 돼 생성 작업을 실패로 닫습니다 jobId={}",
						MAX_REGISTRATION_ATTEMPTS, job.requestId(), exception);
			} else {
				log.warn("작품 등록에 실패해 {} 뒤에 다시 시도합니다 jobId={}", delay, job.requestId(), exception);
			}
			return;
		}

		if (stored.reused()) {
			// 같은 모델·프롬프트·seed 면 바이트가 같아 uk_artworks_creator_image_hash 에 걸린다.
			log.info("같은 그림이 이미 있어 기존 작품을 가리킵니다 jobId={} artworkId={}",
					job.requestId(), stored.artworkId());
		}
		if (!transaction.succeed(job.requestId(), stored.artworkId(), clock.instant())) {
			// 다른 worker 가 먼저 끝냈다. 같은 키로 등록했으므로 같은 작품이다
			log.info("다른 곳이 먼저 작품 등록을 끝냈습니다 jobId={}", job.requestId());
		}
	}

	/** n 번째 실패 뒤의 대기. 15초·30초·1분 … 10분 */
	static Duration retryDelay(int failures) {
		int shift = Math.min(Math.max(failures - 1, 0), 10);
		Duration delay = FIRST_RETRY_DELAY.multipliedBy(1L << shift);
		return delay.compareTo(MAX_RETRY_DELAY) > 0 ? MAX_RETRY_DELAY : delay;
	}

	private static String title(String prompt) {
		String trimmed = prompt == null ? "" : prompt.strip();
		if (trimmed.isEmpty()) {
			return "생성 이미지";
		}
		if (trimmed.length() <= TITLE_LIMIT) {
			return trimmed;
		}
		// substring 으로 자르면 이모지가 경계에 걸렸을 때 짝 없는 서로게이트가 남아 글자가 깨진다.
		return trimmed.substring(0, trimmed.offsetByCodePoints(0, trimmed.codePointCount(0, TITLE_LIMIT)));
	}
}
