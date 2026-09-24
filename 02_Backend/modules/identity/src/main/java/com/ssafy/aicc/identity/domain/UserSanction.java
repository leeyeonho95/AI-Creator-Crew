package com.ssafy.aicc.identity.domain;

import java.time.OffsetDateTime;

import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 어뷰징 판정 한 건(SC-31).
 *
 * <p>한 사람에 판정은 하나다. 단계를 올리고 내리는 것은 이 행을 갱신하는 것이지 쌓는 것이
 * 아니다 - 쌓으면 화면이 어느 것을 현재 상태로 볼지 매번 정해야 한다({@code
 * ArtworkReviewDecision} 과 같은 판단이다). 그래서 {@code user_id} 가 PK 다.
 *
 * <p><b>시각은 {@code @UpdateTimestamp} 다.</b> {@code ArtworkReviewDecision} 은
 * {@code @CreationTimestamp} 를 쓰지만 이쪽은 다르다 - 검수는 한 번 판단하면 끝이고,
 * 제재는 단계가 오르내린다. 「언제 이 상태가 됐나」가 최신이어야 다음 사람이 판단을 이어받는다.
 */
@Entity
@Table(name = "user_sanctions", schema = "identity")
public class UserSanction {

	@Id
	@Column(name = "user_id")
	private Long userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private UserSanctionStatus status;

	/** 판정 근거. 라벨만으로는 다음 사람이 판단을 이어받을 수 없다. */
	@Column(nullable = false, length = 500)
	private String note;

	/** 판정한 관리자. 사람이 한 판단이므로 누가 했는지가 기록의 일부다. */
	@Column(name = "decided_by", nullable = false)
	private Long decidedBy;

	@UpdateTimestamp
	@Column(name = "decided_at", nullable = false)
	private OffsetDateTime decidedAt;

	/**
	 * 이 제재가 ACTIVE 계정을 정지시켰는가(V52). 제재 단계를 SUSPENDED 에서 내릴 때 이 표시가 있어야만 계정을 되살린다 — 다른
	 * 길(계정 상태 명령)로 정지된 계정을 제재가 풀지 않게 한다.
	 */
	@Column(name = "account_suspended_by_sanction", nullable = false)
	private boolean accountSuspendedBySanction;

	protected UserSanction() {
	}

	private UserSanction(Long userId, UserSanctionStatus status, String note, Long decidedBy,
			boolean accountSuspendedBySanction) {
		this.userId = userId;
		this.status = status;
		this.note = note == null ? "" : note;
		this.decidedBy = decidedBy;
		this.accountSuspendedBySanction = accountSuspendedBySanction;
	}

	/**
	 * {@code NORMAL} 도 저장한다. 제재를 푼 기록이 남지 않으면 「검토했고 문제가 없었다」는
	 * 판단이 사라져서, 다음 사람이 같은 유저를 처음부터 다시 본다(V25 주석과 같은 이유다).
	 */
	public static UserSanction of(Long userId, UserSanctionStatus status, String note, Long decidedBy,
			boolean accountSuspendedBySanction) {
		return new UserSanction(userId, status, note, decidedBy, accountSuspendedBySanction);
	}

	public Long getUserId() {
		return userId;
	}

	public UserSanctionStatus getStatus() {
		return status;
	}

	public String getNote() {
		return note;
	}

	public Long getDecidedBy() {
		return decidedBy;
	}

	public OffsetDateTime getDecidedAt() {
		return decidedAt;
	}

	public boolean isAccountSuspendedBySanction() {
		return accountSuspendedBySanction;
	}
}
