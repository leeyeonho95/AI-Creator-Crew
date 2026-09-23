package com.ssafy.aicc.identity.service;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.storage.ArtworkImageInspector;
import com.ssafy.aicc.identity.application.ProfileImageUrlProvider;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;

/**
 * 프로필 사진 올리기(SC-27).
 *
 * <p><b>작품 업로드와 길이 다르다.</b> 작품은 presigned 3단계로 브라우저가 S3 에 직접 올린다 —
 * 10MB 짜리가 우리 서버를 거치면 대역이 아깝기 때문이다. 얼굴 사진은 2MB 이하라 그럴 이유가
 * 없고, 3단계로 만들면 화면이 「고르는 즉시 올린다」를 못 지킨다. 여기서는 multipart 로 받는다.
 *
 * <p><b>규격도 다르다.</b> 작품은 짧은 변 1024px · 10MB 인데 그건 겨루는 그림의 규격이다.
 * 얼굴 사진에 그대로 대면 휴대폰으로 찍은 것이 거의 다 거부된다. 화면과 같은 값으로 본다
 * (`features/account/ui/AvatarPicker`).
 *
 * <p><b>DB 에는 키만 넣는다.</b> 버킷이 비공개라 주소에 서명이 붙고 서명은 만료된다 —
 * 주소를 저장하면 그 시간이 지난 뒤 사진이 통째로 깨진다.
 */
@Service
public class ProfileImageService implements ProfileImageUrlProvider {

	/** 화면과 같은 값이어야 한다. 서버가 더 빡빡하면 화면에서 통과한 것이 여기서 막힌다. */
	static final long MAX_BYTES = 2L * 1024 * 1024;
	static final int MIN_SIDE = 128;

	private static final Map<String, String> EXTENSION = Map.of(
			"image/png", "png",
			"image/jpeg", "jpg",
			"image/webp", "webp");

	private final ArtworkImageInspector inspector;
	private final ArtworkObjectStorage storage;
	private final MySettingsQuery settingsQuery;
	private final MySettingsService settingsService;

	public ProfileImageService(
			ArtworkImageInspector inspector,
			ArtworkObjectStorage storage,
			MySettingsQuery settingsQuery,
			MySettingsService settingsService
	) {
		this.inspector = inspector;
		this.storage = storage;
		this.settingsQuery = settingsQuery;
		this.settingsService = settingsService;
	}

	/**
	 * 올리고 바뀐 설정을 돌려준다.
	 *
	 * <p>주소만 주지 않는다 — 화면이 PATCH 를 한 번 더 치는 사이 옛 사진을 들고 있는 구간이
	 * 생긴다. 지우기도 같은 이유로 설정 전체를 돌려준다.
	 *
	 * <p><b>옛 파일을 지우지 않는다.</b> 같은 사람이 여러 번 바꾸면 쓰레기가 남지만, 지우다
	 * 실패하면 방금 올린 사진이 사라지는 쪽이 더 나쁘다. 정리는 나중에 일괄로 한다.
	 */
	@Transactional
	public MySettingsView upload(long userId, byte[] bytes, String contentType) {
		ArtworkImageInspector.InspectedImage image =
				inspector.inspect(bytes, contentType, MAX_BYTES, MIN_SIDE);

		String key = objectKey(userId, image.contentType());
		storage.write(key, bytes, image.contentType());
		settingsQuery.setProfileImage(userId, key);

		return settingsService.get(userId);
	}

	/**
	 * 이 사람 사진의 화면용 주소. 없으면 null.
	 *
	 * <p><b>세션 응답(`/api/users/me`)이 이걸 쓴다.</b> 네브바 아바타가 거기서 오는데 그 응답에
	 * 칸이 없어서 <b>동그라미가 늘 비어 있었다.</b>
	 *
	 * <p>{@code CurrentUserResult} 에 얹지 않는 이유는 {@code profile_image} 가 JPA 엔티티에
	 * 매핑돼 있지 않기 때문이다 — V16 이 더한 열 개를 매핑하면 identity 도메인이 화면 설정으로
	 * 부푼다는 결정이 있었고({@code MySettingsQuery} 주석), 그 결정을 뒤집을 만한 일이 아니다.
	 */
	@Transactional(readOnly = true)
	public String urlOf(long userId) {
		return settingsService.imageUrlOf(settingsQuery.find(userId).profileImage());
	}

	/**
	 * {@code avatars/{userId}/{uuid}.{ext}}.
	 *
	 * <p>사용자 번호를 앞에 두면 나중에 한 사람 것만 지우거나 세기 좋다. 파일 이름은 uuid 다 —
	 * 올린 이름을 그대로 쓰면 같은 이름이 서로를 덮고, 이름 자체가 개인정보일 수도 있다.
	 */
	private static String objectKey(long userId, String contentType) {
		String extension = EXTENSION.getOrDefault(contentType.toLowerCase(Locale.ROOT), "img");
		return "avatars/%d/%s.%s".formatted(userId, UUID.randomUUID(), extension);
	}
}
