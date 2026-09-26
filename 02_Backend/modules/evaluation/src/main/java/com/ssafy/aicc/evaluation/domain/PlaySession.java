package com.ssafy.aicc.evaluation.domain;

import java.time.Instant;

import com.ssafy.aicc.evaluation.pairing.PlayMode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * 투표 세션의 영속 기록. 첫 pick에서만 생성한다. 화면 진입·새로고침만으로는 만들지 않는다.
 *
 * <p>진행 중 상태(미소비 Pair, 큐)는 Redis가 갖고 이 Entity는 보상 멱등키와 완료 수의 정본이다.
 * 다른 모듈 Entity와 연관을 걸지 않고 ID만 갖는다. FK는 DB가 지킨다.
 */
@Entity
@Table(name = "play_sessions", schema = "evaluation")
public class PlaySession {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "session_key", nullable = false, length = 64, updatable = false)
	private String sessionKey;

	@Column(name = "user_id", nullable = false, updatable = false)
	private Long userId;

	@Column(name = "style_tag_id", nullable = false, updatable = false)
	private Long styleTagId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20, updatable = false)
	private PlayMode mode;

	@Column(name = "target_pairs", updatable = false)
	private Integer targetPairs;

	@Column(name = "completed_pairs", nullable = false)
	private int completedPairs;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private PlaySessionProgress status;

	@Column(name = "reward_claim_id")
	private Long rewardClaimId;

	@Column(name = "started_at", nullable = false, updatable = false)
	private Instant startedAt;

	@Column(name = "finished_at")
	private Instant finishedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	protected PlaySession() {
	}

	private PlaySession(
			String sessionKey,
			Long userId,
			Long styleTagId,
			PlayMode mode,
			Integer targetPairs,
			Instant startedAt,
			Instant now
	) {
		this.sessionKey = requireSessionKey(sessionKey);
		this.userId = requirePositive(userId, "userId");
		this.styleTagId = requirePositive(styleTagId, "styleTagId");
		this.mode = requireNonNull(mode, "mode");
		this.targetPairs = requireTargetPairs(targetPairs);
		this.completedPairs = 0;
		this.status = PlaySessionProgress.IN_PROGRESS;
		this.startedAt = requireNonNull(startedAt, "startedAt");
		this.createdAt = requireNonNull(now, "now");
		this.updatedAt = now;
	}

	public static PlaySession start(
			String sessionKey,
			long userId,
			long styleTagId,
			PlayMode mode,
			Integer targetPairs,
			Instant startedAt,
			Instant now
	) {
		return new PlaySession(sessionKey, userId, styleTagId, mode, targetPairs, startedAt, now);
	}

	/** pick 하나가 저장될 때마다 호출한다. 행 잠금 안에서만 호출해야 한다. */
	public void recordPick(Instant now) {
		if (status != PlaySessionProgress.IN_PROGRESS) {
			throw new IllegalStateException("completed session cannot record a pick");
		}
		this.completedPairs += 1;
		this.updatedAt = requireNonNull(now, "now");
	}

	/** 세션을 완료한다. 이미 완료됐으면 false를 돌려주고 아무것도 바꾸지 않는다. */
	public boolean complete(Long rewardClaimId, Instant now) {
		if (status == PlaySessionProgress.COMPLETED) {
			return false;
		}
		this.status = PlaySessionProgress.COMPLETED;
		this.rewardClaimId = rewardClaimId;
		this.finishedAt = requireNonNull(now, "now");
		this.updatedAt = now;
		return true;
	}

	public Long getId() {
		return id;
	}

	public String getSessionKey() {
		return sessionKey;
	}

	public Long getUserId() {
		return userId;
	}

	public Long getStyleTagId() {
		return styleTagId;
	}

	public PlayMode getMode() {
		return mode;
	}

	public Integer getTargetPairs() {
		return targetPairs;
	}

	public int getCompletedPairs() {
		return completedPairs;
	}

	public PlaySessionProgress getStatus() {
		return status;
	}

	public Long getRewardClaimId() {
		return rewardClaimId;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getFinishedAt() {
		return finishedAt;
	}

	private static String requireSessionKey(String sessionKey) {
		if (sessionKey == null || sessionKey.isBlank()) {
			throw new IllegalArgumentException("sessionKey must not be blank");
		}
		if (sessionKey.length() > 64) {
			throw new IllegalArgumentException("sessionKey must not exceed 64 characters");
		}
		return sessionKey;
	}

	private static Integer requireTargetPairs(Integer targetPairs) {
		if (targetPairs != null && targetPairs <= 0) {
			throw new IllegalArgumentException("targetPairs must be positive when present");
		}
		return targetPairs;
	}

	private static Long requirePositive(Long value, String field) {
		if (value == null || value <= 0) {
			throw new IllegalArgumentException(field + " must be positive");
		}
		return value;
	}

	private static <T> T requireNonNull(T value, String field) {
		if (value == null) {
			throw new IllegalArgumentException(field + " must not be null");
		}
		return value;
	}
}
