package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.studio.application.GeneratedArtworkPort.StoreGeneratedArtwork;
import com.ssafy.aicc.studio.application.GeneratedArtworkPort.StoredArtwork;
import com.ssafy.aicc.studio.application.StudioResultTransaction.JobSnapshot;

/**
 * `gpu_result_queue` 결과를 잡에 반영한다(설계 문서 3절 「결과 처리 트랜잭션」).
 *
 * <p><b>멱등하다.</b> 같은 결과가 두 번 와도 이미 끝난 잡은 건드리지 않는다. 워커는 실패를
 * 재배달하지 않지만 브로커 재시작이나 ack 유실로 같은 메시지가 다시 올 수 있다.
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
		JobSnapshot job = found.get();
		if (job.terminal()) {
			return;
		}

		if (!result.success()) {
			if (EXPIRED.equals(result.errorCode())) {
				log.info("데드라인이 지나 워커가 버린 작업 jobId={}", result.jobId());
			}
			transaction.fail(result.jobId(), result.errorCode(), result.message(), clock.instant());
			return;
		}

		StoredArtwork stored;
		try {
			// 객체를 읽는 것이 설계 문서 3절의 headObject 검증을 겸한다. 못 읽으면 없는 것이다.
			stored = artworkPort.store(new StoreGeneratedArtwork(
					job.userId(),
					objectKey(job, result),
					title(job.prompt()),
					job.prompt(),
					job.modelId(),
					result.seed() == null ? null : result.seed().toString(),
					result.width() == null ? 0 : result.width(),
					result.height() == null ? 0 : result.height()));
		} catch (GeneratedObjectMissingException exception) {
			log.warn("성공 회신인데 생성물이 없습니다 jobId={}", result.jobId(), exception);
			transaction.fail(result.jobId(), STORAGE_MISSING, exception.getMessage(), clock.instant());
			return;
		}

		if (stored.reused()) {
			// 같은 모델·프롬프트·seed 면 바이트가 같아 uk_artworks_creator_image_hash 에 걸린다.
			log.info("같은 그림이 이미 있어 기존 작품을 가리킵니다 jobId={} artworkId={}",
					result.jobId(), stored.artworkId());
		}
		if (!transaction.succeed(result.jobId(), stored.artworkId(), result, clock.instant())) {
			// 객체를 내려받는 동안(수백 ms~수 초) 리퍼가 데드라인으로 잡을 내렸다. 작품은 이미
			// 커밋됐고 홀드는 풀렸다 - 돈을 안 받은 그림이 남는다. 숨김 상태라 공개되지는
			// 않지만 누가 치울지는 정해져 있지 않으므로 찾을 수 있게 남긴다.
			log.error("결과 반영 직전에 잡이 종료돼 주인 없는 작품이 남았습니다 jobId={} artworkId={}",
					result.jobId(), stored.artworkId());
		}
	}

	/**
	 * 워커가 준 키보다 우리가 정한 키를 믿는다. 큐 메시지의 키를 그대로 쓰면 버킷 아무 데나
	 * 가리키게 만들 수 있다.
	 */
	private static String objectKey(JobSnapshot job, GpuJobResult result) {
		if (result.objectKey() != null && !result.objectKey().equals(job.outputKey())) {
			log.warn("워커가 다른 키를 돌려줬습니다 expected={} actual={}", job.outputKey(), result.objectKey());
		}
		return job.outputKey();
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
