package com.ssafy.aicc.studio.domain;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 스튜디오에서 고를 수 있는 생성 모델. 화면·과금용 필드만 갖는다
 * (설계: `docs/features/studio-image-generation.md` 5절).
 *
 * <p>실제 픽셀 치수·스텝 수·체크포인트 경로는 AI 서버 레지스트리가 정본이고 밖으로 나가지 않는다.
 * 이 표는 그중 프론트 계약(`schema.ts` `StudioModelSchema`)이 받는 일곱 필드만 담은 사본이다.
 *
 * <p>사본을 두는 이유는 EC2 → GPU 방향이 교육망에서 막혀 있어 Spring 이 AI 서버의
 * `GET /models` 를 동기 호출할 수 없기 때문이다. AI 레지스트리를 고치면 이 표도 같이 고쳐야 한다.
 *
 * <p>다만 {@code is_active} 는 동기화 대상이 아니다. AI 레지스트리의 같은 이름 필드는 가중치가
 * 디스크에 있는지를 뜻하지만({@code ready_of}), 이 컬럼은 노출 여부를 사람이 끄고 켜는 운영
 * 레버다. 둘이 달라질 수 있다 — 가중치가 없는 모델을 켜 두면 목록에는 뜨고 생성만 실패한다.
 *
 * <p>운영 중 갱신은 SQL 로 한다. 애플리케이션에 수정 경로를 두지 않아 갱신 메서드가 없다.
 */
@Entity
@Table(name = "studio_models", schema = "studio")
public class StudioModel {

	@Id
	@Column(nullable = false, length = 50, updatable = false)
	private String id;

	@Column(name = "display_name", nullable = false, length = 100)
	private String displayName;

	@Column(name = "price_token", nullable = false)
	private int priceToken;

	@Column(name = "sort_order", nullable = false)
	private int sortOrder;

	@Column(name = "is_active", nullable = false)
	private boolean active;

	/**
	 * 기준 그림을 받아 <b>고칠 수 있는</b> 모델인가(V28).
	 *
	 * <p>AI 가이드가 켜지면 화면이 이 값을 보고 고칠 수 있는 모델로 바꾸고 선택을 잠근다.
	 * 못 고치는 모델은 시드만 물려주고 구도가 안 남아, 화풍만 바꿔도 그림이 통째로 달라진다.
	 *
	 * <p>05_ML {@code registry.py} 의 {@code backend == "gms"} 와 같은 값이어야 한다.
	 */
	@Column(name = "can_edit", nullable = false)
	private boolean canEdit;

	// text[] · integer[] 배열 칼럼이다. 기본 매핑으로는 ddl-auto=validate 가 타입을 맞추지 못한다.
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(nullable = false, columnDefinition = "text[]")
	private String[] aspects;

	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(nullable = false, columnDefinition = "integer[]")
	private Integer[] resolutions;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected StudioModel() {
	}

	public String getId() {
		return id;
	}

	public String getDisplayName() {
		return displayName;
	}

	public int getPriceToken() {
		return priceToken;
	}

	public int getSortOrder() {
		return sortOrder;
	}

	public boolean isCanEdit() {
		return canEdit;
	}

	public boolean isActive() {
		return active;
	}

	/** 방어 복사. 배열은 record 로 감싸도 내용이 공유되므로 밖으로 그대로 내보내지 않는다. */
	public String[] getAspects() {
		return aspects.clone();
	}

	public Integer[] getResolutions() {
		return resolutions.clone();
	}
}
