package com.ssafy.aicc.identity.profile;

import java.util.List;
import java.util.Optional;

import com.ssafy.aicc.common.composition.MentorFragments.MentoringProfile;
import com.ssafy.aicc.common.composition.MentorFragments.SettingsPatch;
import com.ssafy.aicc.common.composition.ProfileFragments.ArtworkProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.EvaluationProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.ProfileCard;

/**
 * 프로필 조각의 출처(결정 #37 §5). 같은 프로세스 구현(app 단독)과 내부 API 구현(MSA 스택)이 있고
 * {@code aicc.composition.remote.enabled} 가 고른다. 조각이 응답하지 않으면 {@code EXTERNAL_SERVICE_UNAVAILABLE} 를 던진다.
 */
public interface ProfileSources {

	/** Identity. 없거나 활동 중이 아니면 빈 값 */
	Optional<ProfileCard> card(long userId);

	/** Evaluation. @param best 대표작 후보 수 */
	EvaluationProfile evaluation(long userId, int best);

	/** Evaluation. 멘토 자격만(자기 작품만 보는 가벼운 판정) */
	boolean qualifiedByRecord(long userId);

	/** Artwork. @param picked 지금 공개인지 확인할 대표작 후보 번호 */
	ArtworkProfile artwork(long userId, int recent, List<Long> picked);

	/** Mentoring. 요청·답변 수와 저장된 멘토 설정(6단계 정책 2) */
	MentoringProfile mentoring(long userId);

	/** Mentoring. 보낸 칸만 바꾼다. 같은 값으로 다시 보내도 결과가 같다 */
	MentoringProfile updateMentorSettings(long userId, SettingsPatch patch);
}
