package com.ssafy.aicc.common.identity;

/**
 * 같은 프로세스 안에 있는 사용자 읽기 모델. {@code identity.user-created}·{@code identity.profile-changed} 를
 * 기록하는 트랜잭션에서 바로 받는다. 읽기 모델이 여럿이면(app 의 {@code user_profiles}, Artwork 의
 * {@code creator_profiles}) 모두 받는다. Identity 모듈과 소비 모듈이 서로를 import 하지 않도록 계약을 여기 둔다.
 *
 * <p><b>왜 있나.</b> 운영은 아직 app 하나로 배포한다. 이때 읽기 모델을 HTTP relay 로만 채우면 relay 설정
 * (켜기·키·주소)이 하나만 빠져도 새 사용자가 읽기 모델에 들어오지 않고, 그 표를 JOIN 하는 화면에서 사라진다.
 * 같은 프로세스면 같은 트랜잭션에 반영해 설정과 지연 없이 맞춘다. identity-service 에는 구현이 없으므로
 * 그쪽은 늘 relay 로 보낸다.
 */
public interface LocalIdentityEventSink {

	/**
	 * @param payload {@code IdentityOutbox.ProfileSnapshot} JSON. HTTP 로 보내는 payload 와 같다
	 * @return 반영했거나 이미 반영돼 있으면 true. 계약을 어긴 스냅샷이라 받지 않았으면 false
	 */
	boolean accept(String eventId, String eventType, String payload);
}
