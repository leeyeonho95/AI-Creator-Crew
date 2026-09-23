package com.ssafy.aicc.identity.service;

import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.NicknameService;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.mentoring.service.MentoringPolicy;

/**
 * 내 정보 조회·수정(SC-27).
 *
 * <p>닉네임만 {@link NicknameService} 에 맡긴다. 길이·중복 규칙과 다른 화면에 미치는 영향이
 * 거기 모여 있어서다. 나머지는 규칙이 없는 토글이라 여기서 바로 쓴다.
 */
@Service
public class MySettingsService {

	/** DB 는 `artwork_generation_metadata.prompt_visibility` 와 같은 표기를 쓴다. */
	private static final Set<String> PROMPT_DEFAULTS = Set.of("PUBLIC", "FOR_SALE", "PRIVATE");

	private final MySettingsQuery settingsQuery;
	private final NicknameService nicknameService;
	private final ArtworkImageUrlResolver imageUrlResolver;

	public MySettingsService(
			MySettingsQuery settingsQuery,
			NicknameService nicknameService,
			ArtworkImageUrlResolver imageUrlResolver
	) {
		this.settingsQuery = settingsQuery;
		this.nicknameService = nicknameService;
		this.imageUrlResolver = imageUrlResolver;
	}

	/**
	 * 저장된 오브젝트 키를 화면이 쓸 주소로 푼다.
	 *
	 * <p>버킷이 비공개라 서명이 붙는다. 서명은 만료되므로 <b>저장은 키로, 응답은 주소로</b> 한다.
	 * 사진이 없으면 null 이고, 그건 정상이다.
	 */
	String imageUrlOf(String objectKey) {
		return objectKey == null || objectKey.isBlank() ? null : imageUrlResolver.resolve(objectKey);
	}

	@Transactional(readOnly = true)
	public MySettingsView get(long userId) {
		return toView(userId, settingsQuery.find(userId));
	}

	/**
	 * 보낸 칸만 바꾼다.
	 *
	 * <p>수정 뒤 <b>다시 읽어서</b> 돌려준다. 화면이 응답 전체를 캐시에 덮어쓰므로
	 * (`applySettings`), 우리가 조립한 값을 주면 DB 와 어긋난 채로 화면에 남는다.
	 */
	@Transactional
	public MySettingsView update(long userId, MySettingsQuery.Patch patch, String nickname) {
		if (patch.promptDefault() != null && !PROMPT_DEFAULTS.contains(patch.promptDefault())) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "프롬프트 공개 범위 값이 아닙니다.");
		}
		if (nickname != null && !nickname.isBlank()) {
			nicknameService.update(userId, nickname);
		}
		settingsQuery.update(userId, patch);
		return toView(userId, settingsQuery.find(userId));
	}

	/**
	 * 프로필 사진을 지운다. 수정과 마찬가지로 <b>다시 읽어서</b> 돌려준다 —
	 * 화면이 응답 전체를 캐시에 덮어쓴다.
	 */
	@Transactional
	public MySettingsView clearProfileImage(long userId) {
		settingsQuery.clearProfileImage(userId);
		return toView(userId, settingsQuery.find(userId));
	}

	private MySettingsView toView(long userId, MySettingsQuery.Settings settings) {
		return new MySettingsView(
				settings.nickname(),
				// V17 백필을 거치지 않은 행이 남아 있어도 비지 않게 한다.
				// CurrentUserQueryService 와 같은 대체값이다 - 다르면 화면 두 곳의 @핸들이 갈린다.
				settings.handle() != null ? settings.handle() : User.defaultHandle(userId),
				imageUrlOf(settings.profileImage()),
				settings.publicProfile(),
				settings.rankVisible(),
				// 화면 스키마는 소문자다(z.enum(['public','for_sale','private'])).
				settings.promptDefault().toLowerCase(Locale.ROOT),
				mentor(settings),
				new MySettingsView.Notify(
						settings.notifyMentoringRequest(),
						settings.notifyMentoringAnswer(),
						settings.notifyTierChange(),
						settings.notifyWeeklyDigest()));
	}

	/**
	 * 멘토가 아니면 <b>객체째 null</b>이다. 화면이 「없으면 이 칸이 아예 안 나온다」로 쓴다 —
	 * 0 을 채워 보내면 「단가 0원 멘토」가 화면에 뜬다.
	 *
	 * <p>단가·한도는 멘토가 된 뒤 정하므로 아직 비어 있을 수 있다. 스키마가
	 * {@code z.number()} 라 null 을 못 받으므로 숫자로 채워 보낸다.
	 *
	 * <p><b>한도의 기본값은 멘토 목록과 같아야 한다.</b> 여기만 0 으로 두던 탓에 같은 멘토가
	 * 목록에서는 「하루 3건」, 설정에서는 「하루 0건」이었다. 0 은 컨트랙트 범위(1~10) 밖이라
	 * 「체인에 반영」이 영영 안 눌렸다.
	 *
	 * <p>단가도 같다. 안 정했으면 {@code MentoringPolicy.DEFAULT_PRICE} 로 보여준다 — 0 은
	 * 컨트랙트 범위(1~1000) 밖이라 「체인에 반영」이 영영 안 눌린다. 기존 멘토는
	 * {@code V24} 가 같은 값으로 채웠다.
	 */
	private static MySettingsView.Mentor mentor(MySettingsQuery.Settings settings) {
		if (!settings.isMentor()) {
			return null;
		}
		return new MySettingsView.Mentor(
				true,
				settings.mentorPrice() == null ? MentoringPolicy.DEFAULT_PRICE : settings.mentorPrice(),
				settings.mentorDailyLimit() == null
						? MentoringPolicy.DEFAULT_DAILY_LIMIT : settings.mentorDailyLimit());
	}
}
