package com.ssafy.aicc.identity.service;

/**
 * 설정을 읽고 쓴다.
 *
 * <p><b>JPA 를 쓰지 않는다.</b> V16 이 더한 컬럼 열 개를 `User` 엔티티에 매핑하면 identity 모듈의
 * 도메인이 화면 설정으로 부풀고, 닉네임·지갑처럼 규칙이 있는 필드와 단순 토글이 한 클래스에 섞인다.
 * `ddl-auto: validate` 는 <b>매핑된 컬럼만</b> 확인하므로 매핑하지 않아도 문제가 없다.
 */
public interface MySettingsQuery {

	Settings find(long userId);

	/** null 인 칸은 건드리지 않는다. 화면이 바뀐 것만 보내기 때문이다(`Partial<Settings>`). */
	/** @param nickname 비었거나 null 이면 그대로 둔다 */
	void update(long userId, String nickname, Patch patch);

	/**
	 * 프로필 사진을 지운다.
	 *
	 * <p><b>{@link Patch} 로는 못 한다.</b> 거기서 null 은 「안 바꾼다」는 뜻이라 「비운다」를
	 * 표현할 칸이 없다. 화면이 스위치 하나만 바꿔 보내도 {@code profileImage} 는 늘 null 로
	 * 들어오므로, 그걸 「지우기」로 읽으면 <b>토글을 누를 때마다 사진이 날아간다.</b>
	 *
	 * <p>Jackson 으로는 「키 없음」과 「명시적 null」을 가를 수 없다 — {@code Optional} 도 둘 다
	 * {@code Optional.empty()} 로 준다. 그래서 지우기는 제 엔드포인트를 갖는다
	 * ({@code DELETE /api/users/me/profile-image}). 올리기가 같은 자리에 POST 로 붙는다.
	 */
	void clearProfileImage(long userId);

	/**
	 * 프로필 사진을 바꾼다.
	 *
	 * <p><b>넣는 값은 URL 이 아니라 오브젝트 키다.</b> 버킷이 비공개라 읽을 때마다 서명을
	 * 새로 만들어야 하는데, 서명된 주소는 유효기간이 있어서 DB 에 박아두면 그 시간이 지난 뒤
	 * 통째로 깨진다. 키만 두고 응답을 만들 때 {@code ArtworkImageUrlResolver} 로 푼다.
	 */
	void setProfileImage(long userId, String objectKey);

	record Settings(
			String nickname,
			String handle,
			String profileImage,
			boolean publicProfile,
			boolean rankVisible,
			String promptDefault,
			boolean isMentor,
			Integer mentorPrice,
			Integer mentorDailyLimit,
			boolean notifyMentoringRequest,
			boolean notifyMentoringAnswer,
			boolean notifyTierChange,
			boolean notifyWeeklyDigest
	) {
	}

	record Patch(
			Boolean publicProfile,
			Boolean rankVisible,
			String promptDefault,
			Integer mentorPrice,
			Integer mentorDailyLimit,
			/**
			 * 멘토링을 받지 않겠다고 껐는가.
			 *
			 * <p><b>켜는 칸은 없다.</b> 자격은 계산으로 나오므로 켤 일이 없고, 사람이 정할 수
			 * 있는 것은 「그래도 안 하겠다」뿐이다. 화면의 「멘토링 받기」 스위치가 이 값의
			 * 반대다 — 지금까지 그 스위치는 <b>아무 데도 저장되지 않았다.</b>
			 */
			Boolean mentorOptedOut,
			Boolean notifyMentoringRequest,
			Boolean notifyMentoringAnswer,
			Boolean notifyTierChange,
			Boolean notifyWeeklyDigest
	) {

		/** 바꿀 것이 하나도 없으면 UPDATE 를 아예 보내지 않는다. */
		public boolean isEmpty() {
			return publicProfile == null && rankVisible == null && promptDefault == null
					&& mentorPrice == null && mentorDailyLimit == null && mentorOptedOut == null
					&& notifyMentoringRequest == null && notifyMentoringAnswer == null
					&& notifyTierChange == null && notifyWeeklyDigest == null;
		}
	}
}
