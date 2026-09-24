package com.ssafy.aicc.mentoring.domain;

import java.math.BigInteger;
import java.time.Instant;
import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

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
 * 멘토링 요청 한 건(SC-20 ~ SC-22).
 *
 * <p><b>돈은 여기 없다.</b> 예치·지급은 {@code MentoringEscrow} 컨트랙트가 정본이고 이 행은
 * 그것을 가리키는 열쇠와 읽기용 그림자다. 목록 한 번에 멘토 수십 명의 상태를 체인에서
 * 읽으면 RPC 가 그만큼 나가므로, 화면은 이 표를 읽고 돈은 체인으로 움직인다.
 *
 * <p><b>{@code price} 는 요청 시점에 굳힌다.</b> 멘토가 나중에 단가를 올려도 이미 걸린 요청의
 * 금액이 따라 오르면 안 된다 — 예치된 금액은 그때 그 값이다.
 *
 * <p>{@code app} 에 두는 이유는 사용자·작품·평가·체인을 한 화면에 모으기 때문이다.
 * 도메인 모듈끼리는 Gradle 의존이 막혀 있다({@code ArtworkReviewDecision} 과 같은 자리).
 */
@Entity
@Table(name = "mentoring_threads", schema = "mentoring")
public class MentoringThread {

	/** 요청이 살아 있는 시간. 지나면 토큰이 요청자에게 돌아간다(SC-20). */
	public static final java.time.Duration LIFETIME = java.time.Duration.ofHours(72);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "asker_id", nullable = false, updatable = false)
	private Long askerId;

	@Column(name = "mentor_id", nullable = false, updatable = false)
	private Long mentorId;

	@Column(name = "style_tag_id", nullable = false, updatable = false)
	private Long styleTagId;

	/** 질문에 붙인 작품. 안 붙일 수도 있다 */
	@Column(name = "artwork_id", updatable = false)
	private Long artworkId;

	@Column(nullable = false, updatable = false)
	private String question;

	@Column(nullable = false, updatable = false)
	private int price;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private MentoringStatus status;

	@CreationTimestamp
	@Column(name = "asked_at", nullable = false, updatable = false)
	private OffsetDateTime askedAt;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	@Column(name = "responded_at")
	private Instant respondedAt;

	@Column(name = "answered_at")
	private Instant answeredAt;

	@Column(name = "answer_text")
	private String answerText;

	/** 요청자가 남긴 평가. null 은 「아직 안 했다」다 */
	@Column(name = "helpful")
	private Boolean helpful;

	@Column(nullable = false)
	private boolean archived;

	/** {@code MentoringEscrow} 의 uint256 id. bigint 로는 못 담는다 */
	@Column(name = "escrow_request_id", precision = 78, scale = 0)
	private BigInteger escrowRequestId;

	/** {@code request()} 영수증. 예치를 확인한 증거다 */
	@Column(name = "escrow_tx_hash", length = 66)
	private String escrowTxHash;

	/** {@code release()}·{@code decline()}·{@code refund()} 영수증 */
	@Column(name = "settle_tx_hash", length = 66)
	private String settleTxHash;

	/** 지급·기한 반환이 체인에서 {@code REJECTED}·{@code VOIDED} 로 끝났다. 재검사에서 뺀다(V32) */
	@Column(name = "chain_failure_status", length = 16)
	private String chainFailureStatus;

	@Column(name = "chain_failed_at")
	private Instant chainFailedAt;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	@Version
	private Long version;

	protected MentoringThread() {
	}

	private MentoringThread(
			Long askerId, Long mentorId, Long styleTagId, Long artworkId,
			String question, int price, Instant expiresAt,
			BigInteger escrowRequestId, String escrowTxHash
	) {
		this.askerId = askerId;
		this.mentorId = mentorId;
		this.styleTagId = styleTagId;
		this.artworkId = artworkId;
		this.question = question;
		this.price = price;
		this.status = MentoringStatus.PENDING;
		this.expiresAt = expiresAt;
		this.escrowRequestId = escrowRequestId;
		this.escrowTxHash = escrowTxHash;
	}

	/**
	 * 예치가 확인된 뒤에만 만든다.
	 *
	 * <p><b>영수증 없이 만들지 않는다.</b> 토큰이 안 들어왔는데 요청이 서면 멘토가 공짜로
	 * 일하게 된다. 확인은 {@code MentoringAskService} 가 체인 영수증으로 한다.
	 */
	public static MentoringThread escrowed(
			long askerId, long mentorId, long styleTagId, Long artworkId,
			String question, int price, Instant now,
			BigInteger escrowRequestId, String escrowTxHash
	) {
		return new MentoringThread(
				askerId, mentorId, styleTagId, artworkId,
				question, price, now.plus(LIFETIME), escrowRequestId, escrowTxHash);
	}

	/** 멘토가 수락한다. 토큰은 아직 에스크로에 있다. */
	public void accept(Instant now) {
		this.status = MentoringStatus.ACCEPTED;
		this.respondedAt = now;
	}

	/**
	 * 멘토가 거절한다. 토큰은 요청자에게 돌아간다.
	 *
	 * <p><b>거절은 응답률을 깎지 않는다.</b> 깎으면 멘토가 거절 대신 방치하게 되고,
	 * 방치가 요청자에게 더 나쁘다 — 72시간을 기다려야 돈이 돌아온다.
	 */
	public void decline(Instant now, String txHash) {
		this.status = MentoringStatus.DECLINED;
		this.respondedAt = now;
		this.settleTxHash = txHash;
	}

	/** 답변한다. 이 순간 토큰이 멘토에게 넘어간다(릴레이어가 {@code release()} 호출). */
	public void answer(String text, Instant now, String txHash) {
		this.status = MentoringStatus.ANSWERED;
		this.answerText = text;
		this.answeredAt = now;
		this.settleTxHash = txHash;
	}

	/** 기한이 지나 자동 반환된다. */
	public void expire(String txHash) {
		this.status = MentoringStatus.EXPIRED;
		this.settleTxHash = txHash;
	}

	/**
	 * 지급 영수증만 뒤늦게 적는다.
	 *
	 * <p>답변 시점에 릴레이어가 흔들려 돈을 못 보낸 건을 리퍼가 다시 밀 때 쓴다.
	 * 상태는 이미 {@code ANSWERED} 라 바꾸지 않는다 — 바뀌는 것은 돈이 나갔다는 표시뿐이다.
	 */
	public void recordSettlement(String txHash) {
		this.settleTxHash = txHash;
	}

	/**
	 * 지급·기한 반환이 체인에서 되돌릴 수 없게 끝났다. 상태는 그대로 두고 표시만 한다 — 업무 규칙(답변됨·
	 * 만료 대기)은 바꾸지 않는다. 표시를 지우면 reconciler 가 다시 확인하지만, Blockchain Service 의 요청이
	 * 그대로면 같은 답이 와서 다시 표시된다({@code blockchain-internal-api.md} 멘토링 절).
	 */
	public void recordChainFailure(String failureStatus, Instant now) {
		this.chainFailureStatus = failureStatus;
		this.chainFailedAt = now;
	}

	/**
	 * 운영 재처리로 Blockchain Service 가 같은 요청을 다시 열었다(체인 미지급 확인 뒤). 표시를 지워 reconciler 가 다시 확인하게
	 * 한다 — 이번에는 요청이 REQUESTED 라 새 시도의 결과가 온다.
	 */
	public void clearChainFailure() {
		this.chainFailureStatus = null;
		this.chainFailedAt = null;
	}

	public Instant getChainFailedAt() {
		return chainFailedAt;
	}

	public String getChainFailureStatus() {
		return chainFailureStatus;
	}

	/** 요청자가 남기는 평가. 답변이 있어야 한다. */
	public void rate(boolean helpful) {
		this.helpful = helpful;
	}

	/** 공개 아카이브 전환 동의. 요청자만 바꾼다. */
	public void archive(boolean archived) {
		this.archived = archived;
	}

	public boolean isAsker(long userId) {
		return askerId == userId;
	}

	public boolean isMentor(long userId) {
		return mentorId == userId;
	}

	public Long getId() {
		return id;
	}

	public Long getAskerId() {
		return askerId;
	}

	public Long getMentorId() {
		return mentorId;
	}

	public Long getStyleTagId() {
		return styleTagId;
	}

	public Long getArtworkId() {
		return artworkId;
	}

	public String getQuestion() {
		return question;
	}

	public int getPrice() {
		return price;
	}

	public MentoringStatus getStatus() {
		return status;
	}

	public OffsetDateTime getAskedAt() {
		return askedAt;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

	public Instant getAnsweredAt() {
		return answeredAt;
	}

	public String getAnswerText() {
		return answerText;
	}

	public Boolean getHelpful() {
		return helpful;
	}

	public boolean isArchived() {
		return archived;
	}

	public BigInteger getEscrowRequestId() {
		return escrowRequestId;
	}

	public String getEscrowTxHash() {
		return escrowTxHash;
	}

	public String getSettleTxHash() {
		return settleTxHash;
	}
}
