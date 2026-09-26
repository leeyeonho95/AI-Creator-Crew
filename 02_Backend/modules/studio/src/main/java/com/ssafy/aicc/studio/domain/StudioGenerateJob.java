package com.ssafy.aicc.studio.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 이미지 생성 요청 한 건(설계: `docs/features/studio-image-generation.md` 5절).
 *
 * <p><b>이 행이 곧 토큰 홀드다.</b> 별도 홀드 원장을 두지 않는다 — 잔액의 진실은 온체인
 * `balanceOf` 이고 소각은 사용자가 직접 서명하므로, 우리가 아는 것은 "아직 정산되지 않은 채
 * 잡아 둔 금액"뿐이다. 잡이 실패하거나 만료되면 홀드도 같이 풀린다.
 *
 * <p>다른 모듈 Entity와 연관을 걸지 않고 ID만 갖는다. FK는 DB가 지킨다.
 */
@Entity
@Table(name = "studio_generate_jobs", schema = "studio")
public class StudioGenerateJob {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/**
	 * 화면의 `jobId`. bigint PK를 노출하면 다른 사람의 잡 개수와 생성 속도가 새어 나간다
	 * (설계 문서 5절).
	 */
	@Column(name = "request_id", nullable = false, updatable = false)
	private UUID requestId;

	@Column(name = "user_id", nullable = false, updatable = false)
	private Long userId;

	@Column(name = "model_id", nullable = false, length = 50, updatable = false)
	private String modelId;

	@Column(nullable = false, length = 2000, updatable = false)
	private String prompt;

	@Column(nullable = false, length = 2000, updatable = false)
	private String negative;

	@Column(nullable = false, length = 10, updatable = false)
	private String aspect;

	@Column(nullable = false, updatable = false)
	private int resolution;

	/** 워커가 알려주는 실제 치수. 요청 시점에는 모른다 — AI 레지스트리가 정한다. */
	@Column
	private Integer width;

	@Column
	private Integer height;

	@Column
	private Long seed;

	@Column(name = "output_key", nullable = false, length = 1024, updatable = false)
	private String outputKey;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private StudioJobStatus status;

	/** 요청 시점의 모델 단가를 박아 둔다. 단가가 나중에 바뀌어도 이 잡의 금액은 그대로다. */
	@Column(name = "hold_amount", nullable = false, updatable = false)
	private int holdAmount;

	@Column(name = "settled_at")
	private Instant settledAt;

	/** 소각 영수증. 유니크라 한 영수증이 두 잡을 닫지 못한다(V21). */
	@Column(name = "settle_tx_hash", length = 66)
	private String settleTxHash;

	@Column(name = "artwork_id")
	private Long artworkId;

	@Column(name = "deadline_at", nullable = false, updatable = false)
	private Instant deadlineAt;

	@Column(name = "error_code", length = 50)
	private String errorCode;

	@Column(name = "error_message", length = 500)
	private String errorMessage;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "completed_at")
	private Instant completedAt;

	@Column(name = "elapsed_ms")
	private Integer elapsedMs;

	/** RESULT_RECEIVED 에서 작품 등록을 몇 번 실패했는가(V45) */
	@Column(name = "result_attempts", nullable = false)
	private int resultAttempts;

	/** RESULT_RECEIVED 인 동안 다음에 등록을 시도할 시각. 재시도 worker 가 이 시각이 지난 것을 집는다 */
	@Column(name = "result_next_attempt_at")
	private Instant resultNextAttemptAt;

	@Column(name = "result_last_error", length = 500)
	private String resultLastError;

	protected StudioGenerateJob() {
	}

	private StudioGenerateJob(
			UUID requestId, long userId, String modelId, String prompt, String negative,
			String aspect, int resolution, Long seed, String outputKey, int holdAmount,
			Instant deadlineAt, Instant createdAt
	) {
		this.requestId = requestId;
		this.userId = userId;
		this.modelId = modelId;
		this.prompt = prompt;
		this.negative = negative;
		this.aspect = aspect;
		this.resolution = resolution;
		// 화면이 준 값. 안 줬으면 null 이고, 결과가 오면 워커가 실제로 쓴 값으로 덮인다.
		this.seed = seed;
		this.outputKey = outputKey;
		this.holdAmount = holdAmount;
		this.deadlineAt = deadlineAt;
		this.createdAt = createdAt;
		this.status = StudioJobStatus.QUEUED;
	}

	public static StudioGenerateJob queue(
			UUID requestId, long userId, String modelId, String prompt, String negative,
			String aspect, int resolution, Long seed, String outputKey, int holdAmount,
			Instant deadlineAt, Instant now
	) {
		return new StudioGenerateJob(requestId, userId, modelId, prompt, negative == null ? "" : negative,
				aspect, resolution, seed, outputKey, holdAmount, deadlineAt, now);
	}

	/**
	 * 워커의 성공 회신을 받아 둔다. 작품 등록은 이 뒤에 따로 한다 — Studio DB 와 Artwork DB 를 한 트랜잭션으로 묶지
	 * 않는다(상위 설계 §4.5).
	 *
	 * @param firstAttemptAt 등록을 처음 시도할 시각. 받은 곳이 바로 시도하므로 그동안 재시도 worker 가 겹쳐 집지 않게
	 *                       조금 뒤로 둔다
	 */
	public void receiveResult(Integer width, Integer height, Long seed, Integer elapsedMs, Instant firstAttemptAt) {
		this.status = StudioJobStatus.RESULT_RECEIVED;
		this.width = width;
		this.height = height;
		this.seed = seed;
		this.elapsedMs = elapsedMs;
		this.resultNextAttemptAt = firstAttemptAt;
	}

	/**
	 * 받아 둔 그림을 작품으로 붙인다.
	 *
	 * @param artworkId 같은 바이트의 작품이 이미 있으면 그 id다. 유니크 인덱스
	 *                  {@code uk_artworks_creator_image_hash} 가 중복 INSERT를 막는다
	 */
	public void succeed(long artworkId, Instant now) {
		this.status = StudioJobStatus.SUCCEEDED;
		this.artworkId = artworkId;
		this.resultNextAttemptAt = null;
		this.completedAt = now;
	}

	/** 작품 등록이 실패했다. 다음 시도 시각을 미루고 이유를 남긴다 */
	public void postponeRegistration(String error, Instant nextAttemptAt) {
		this.resultAttempts++;
		this.resultLastError = truncate(error);
		this.resultNextAttemptAt = nextAttemptAt;
	}

	/** 재시도 worker 가 집었다. 부르는 동안 다른 worker 가 같은 잡을 집지 않게 시각을 미룬다 */
	public void leaseRegistration(Instant until) {
		this.resultNextAttemptAt = until;
	}

	/** 홀드도 함께 풀린다 — 상태가 곧 홀드이기 때문이다. */
	public void fail(String errorCode, String errorMessage, Instant now) {
		this.status = StudioJobStatus.FAILED;
		this.resultNextAttemptAt = null;
		this.errorCode = errorCode;
		this.errorMessage = truncate(errorMessage);
		this.completedAt = now;
	}

	/** 리퍼가 부른다. 사용자에게는 실패와 같지만, GPU가 손도 대지 않은 경우다. */
	public void expire(Instant now) {
		this.status = StudioJobStatus.EXPIRED;
		this.errorCode = "GEN_TIMEOUT";
		this.completedAt = now;
	}

	/**
	 * 소각을 확인하고 장부를 닫는다.
	 *
	 * <p>이 순간 홀드가 풀린다 — {@code sumActiveHolds} 가 {@code settled_at IS NULL} 인
	 * 것만 세기 때문이다. <b>체인에서 실제로 태워진 것을 확인한 뒤에만</b> 불러야 한다.
	 * 확인 없이 닫으면 소각하지 않고도 홀드를 풀 수 있다.
	 */
	public void settle(String txHash, Instant now) {
		this.settleTxHash = txHash;
		this.settledAt = now;
	}

	public void markStarted(Instant now) {
		if (this.status == StudioJobStatus.QUEUED) {
			this.status = StudioJobStatus.RUNNING;
			this.startedAt = now;
		}
	}

	private static String truncate(String message) {
		if (message == null) {
			return null;
		}
		return message.length() <= 500 ? message : message.substring(0, 500);
	}

	public Long getId() {
		return id;
	}

	public UUID getRequestId() {
		return requestId;
	}

	public Long getUserId() {
		return userId;
	}

	public String getModelId() {
		return modelId;
	}

	public String getPrompt() {
		return prompt;
	}

	public String getNegative() {
		return negative;
	}

	public String getAspect() {
		return aspect;
	}

	public int getResolution() {
		return resolution;
	}

	public Integer getWidth() {
		return width;
	}

	public Integer getHeight() {
		return height;
	}

	public Long getSeed() {
		return seed;
	}

	public String getOutputKey() {
		return outputKey;
	}

	public StudioJobStatus getStatus() {
		return status;
	}

	public int getHoldAmount() {
		return holdAmount;
	}

	public String getSettleTxHash() {
		return settleTxHash;
	}

	public Instant getSettledAt() {
		return settledAt;
	}

	public Long getArtworkId() {
		return artworkId;
	}

	public Instant getDeadlineAt() {
		return deadlineAt;
	}

	public String getErrorCode() {
		return errorCode;
	}

	public String getErrorMessage() {
		return errorMessage;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getCompletedAt() {
		return completedAt;
	}

	public Integer getElapsedMs() {
		return elapsedMs;
	}

	public int getResultAttempts() {
		return resultAttempts;
	}

	public Instant getResultNextAttemptAt() {
		return resultNextAttemptAt;
	}

	public String getResultLastError() {
		return resultLastError;
	}
}
