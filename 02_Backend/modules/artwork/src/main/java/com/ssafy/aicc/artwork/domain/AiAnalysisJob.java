package com.ssafy.aicc.artwork.domain;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.JsonNode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "ai_analysis_jobs")
public class AiAnalysisJob {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "artwork_id", nullable = false)
	private Long artworkId;

	@Column(nullable = false)
	private int revision;

	@Column(name = "request_id", nullable = false, unique = true)
	private UUID requestId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private AiAnalysisJobStatus status;

	@Column(name = "schema_version", length = 20)
	private String schemaVersion;

	@Column(name = "taxonomy_version", length = 50)
	private String taxonomyVersion;

	@Enumerated(EnumType.STRING)
	@Column(name = "tagging_status", length = 20)
	private AiComponentStatus taggingStatus;

	@Column(name = "tagging_error", length = 500)
	private String taggingError;

	@Enumerated(EnumType.STRING)
	@Column(name = "moderation_status", length = 20)
	private AiComponentStatus moderationStatus;

	@Enumerated(EnumType.STRING)
	@Column(name = "moderation_decision", length = 20)
	private ModerationDecision moderationDecision;

	@Column(name = "tagger_model", length = 150)
	private String taggerModel;

	@Column(name = "moderator_model", length = 150)
	private String moderatorModel;

	@Column(name = "mock_result")
	private Boolean mockResult;

	@Column(name = "elapsed_ms")
	private Integer elapsedMs;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "response_payload", columnDefinition = "jsonb")
	private JsonNode responsePayload;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Column(name = "next_retry_at")
	private OffsetDateTime nextRetryAt;

	@Column(name = "lease_until")
	private OffsetDateTime leaseUntil;

	@Column(name = "error_code", length = 100)
	private String errorCode;

	@Column(name = "error_message", length = 500)
	private String errorMessage;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@Column(name = "started_at")
	private OffsetDateTime startedAt;

	@Column(name = "completed_at")
	private OffsetDateTime completedAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	protected AiAnalysisJob() {
	}

	private AiAnalysisJob(Long artworkId, int revision, UUID requestId) {
		if (artworkId == null) {
			throw new IllegalArgumentException("artworkId must not be null");
		}
		if (revision <= 0) {
			throw new IllegalArgumentException("revision must be positive");
		}
		if (requestId == null) {
			throw new IllegalArgumentException("requestId must not be null");
		}
		this.artworkId = artworkId;
		this.revision = revision;
		this.requestId = requestId;
		this.status = AiAnalysisJobStatus.QUEUED;
	}

	public static AiAnalysisJob queue(Long artworkId, int revision, UUID requestId) {
		return new AiAnalysisJob(artworkId, revision, requestId);
	}

	public Long getId() {
		return id;
	}

	public Long getArtworkId() {
		return artworkId;
	}

	public int getRevision() {
		return revision;
	}

	public UUID getRequestId() {
		return requestId;
	}

	public AiAnalysisJobStatus getStatus() {
		return status;
	}

	public int getAttemptCount() {
		return attemptCount;
	}

	public OffsetDateTime getLeaseUntil() {
		return leaseUntil;
	}

	public AiComponentStatus getTaggingStatus() {
		return taggingStatus;
	}

	public ModerationDecision getModerationDecision() {
		return moderationDecision;
	}

	public AiComponentStatus getModerationStatus() {
		return moderationStatus;
	}

	public Boolean getMockResult() {
		return mockResult;
	}

	public OffsetDateTime getUpdatedAt() {
		return updatedAt;
	}

	public boolean ownsAttempt(int attempt) {
		return status == AiAnalysisJobStatus.RUNNING && attemptCount == attempt;
	}

	public void succeed(OffsetDateTime now, JsonNode payload, String schema, String taxonomy,
			AiComponentStatus tagging, String taggingError, AiComponentStatus moderation,
			ModerationDecision decision, String tagger, String moderator, boolean mock, Integer elapsed) {
		status = AiAnalysisJobStatus.SUCCEEDED;
		completedAt = now;
		leaseUntil = null;
		nextRetryAt = null;
		responsePayload = payload;
		schemaVersion = schema;
		taxonomyVersion = taxonomy;
		taggingStatus = tagging;
		this.taggingError = taggingError;
		moderationStatus = moderation;
		moderationDecision = decision;
		taggerModel = tagger;
		moderatorModel = moderator;
		mockResult = mock;
		elapsedMs = elapsed;
		errorCode = null;
		errorMessage = null;
	}

	public void fail(OffsetDateTime now, String code, boolean retry, Duration delay) {
		status = retry ? AiAnalysisJobStatus.RETRY_WAIT : AiAnalysisJobStatus.FAILED;
		leaseUntil = null;
		nextRetryAt = retry ? now.plus(delay) : null;
		completedAt = retry ? null : now;
		errorCode = code;
		errorMessage = code;
	}
}
