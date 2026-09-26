package com.ssafy.aicc.identity.adapter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.MentorFragments.MentoringProfile;
import com.ssafy.aicc.common.composition.MentorFragments.SettingsPatch;
import com.ssafy.aicc.identity.application.UserPreferenceService.PreferencePatch;
import com.ssafy.aicc.identity.application.UserPreferenceService.Preferences;
import com.ssafy.aicc.identity.profile.ProfileSources;
import com.ssafy.aicc.identity.service.IdentityPreferences;
import com.ssafy.aicc.identity.service.MySettingsQuery;

/**
 * 내 설정 화면을 조립한다. 계정 칸(공개 범위·알림·사진·닉네임)은 Identity 소유라 {@link IdentityPreferences} 로,
 * 멘토 설정은 Mentoring 소유라 조각({@link ProfileSources#mentoring})으로 읽고 쓴다(결정 #32, 6단계 정책 2). app 단독이면 같은
 * 프로세스, MSA 스택이면 Mentoring 내부 API 다. 멘토 자격(성적)은 Evaluation 조각이다.
 *
 * <p>두 주인에 나눠 쓰므로 한 트랜잭션이 아니다. 계정 칸을 먼저 쓰고 멘토 칸을 쓴다 — 뒤쪽이 실패하면 화면은 오류를 받고,
 * 같은 값을 다시 보내면 결과가 같다(보낸 칸만 그 값으로 바꾸는 요청이다).
 */
@Component
class IdentityMySettingsQuery implements MySettingsQuery {

	private static final Logger log = LoggerFactory.getLogger(IdentityMySettingsQuery.class);

	private final IdentityPreferences preferences;

	/** 멘토 설정은 Mentoring 소유다(V35·V53). 표를 직접 읽거나 쓰지 않는다 */
	private final ProfileSources sources;

	IdentityMySettingsQuery(IdentityPreferences preferences, ProfileSources sources) {
		this.preferences = preferences;
		this.sources = sources;
	}

	/**
	 * 멘토 칸을 보여줄지는 <b>is_mentor 가 아니다</b> — 그 칸을 켜주는 코드가 없어서 늘 false 였다. 자격은 작품
	 * 성적으로 나오고 끄는 것만 저장한다. is_mentor 는 수동 부여로 남긴다 — 자격이 없어도 켜 둔 경우를 존중한다.
	 */
	@Override
	public Settings find(long userId) {
		Preferences account = preferences.find(userId);
		MentoringProfile mentor = sources.mentoring(userId);
		return new Settings(
				account.nickname(),
				account.handle(),
				account.profileImage(),
				account.publicProfile(),
				account.rankVisible(),
				account.promptDefault(),
				!mentor.optedOut() && (account.isMentor() || qualifiedByRecord(userId)),
				mentor.price(),
				mentor.dailyLimit(),
				account.notifyMentoringRequest(),
				account.notifyMentoringAnswer(),
				account.notifyTierChange(),
				account.notifyWeeklyDigest());
	}

	/** 보낸 칸만 바꾼다. 전체를 덮어쓰면 두 탭에서 각각 다른 항목을 바꿨을 때 나중 저장이 앞의 것을 되돌린다. */
	@Override
	public void update(long userId, String nickname, Patch patch) {
		boolean nicknameGiven = nickname != null && !nickname.isBlank();
		if (patch.isEmpty() && !nicknameGiven) {
			return;
		}
		// 계정 칸(닉네임 규칙·중복 검사가 있다)을 먼저 쓴다. 가장 흔한 거절이 여기서 나므로 멘토 칸이 반쯤 바뀐 채 남지 않는다
		preferences.update(userId, nickname, new PreferencePatch(
				patch.publicProfile(), patch.rankVisible(), patch.promptDefault(),
				patch.notifyMentoringRequest(), patch.notifyMentoringAnswer(),
				patch.notifyTierChange(), patch.notifyWeeklyDigest()));
		if (patch.mentorPrice() != null || patch.mentorDailyLimit() != null || patch.mentorOptedOut() != null) {
			sources.updateMentorSettings(userId,
					new SettingsPatch(patch.mentorPrice(), patch.mentorDailyLimit(), patch.mentorOptedOut()));
		}
	}

	/**
	 * 성적으로 멘토 자격이 되는가 — 한 화풍에 20경기 이상 작품이 3개 이상. <b>Evaluation 이 응답하지 않으면 자격 없음으로 본다</b> —
	 * 내 설정 화면(계정 칸)이 Evaluation 장애로 통째로 막히지 않게 한다. 그동안 수동 멘토가 아닌 사람에게는 멘토 칸이 잠깐 보이지 않는다.
	 */
	private boolean qualifiedByRecord(long userId) {
		try {
			return sources.qualifiedByRecord(userId);
		} catch (RuntimeException unavailable) {
			log.warn("멘토 자격을 확인하지 못해 자격 없음으로 본다 userId={} error={}", userId, unavailable.toString());
			return false;
		}
	}

	@Override
	public void setProfileImage(long userId, String objectKey) {
		preferences.changeProfileImage(userId, objectKey);
	}

	@Override
	public void clearProfileImage(long userId) {
		preferences.changeProfileImage(userId, null);
	}
}
