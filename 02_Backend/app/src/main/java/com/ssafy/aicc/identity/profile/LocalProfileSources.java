package com.ssafy.aicc.identity.profile;

import java.util.List;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.profile.ArtworkProfileQuery;
import com.ssafy.aicc.common.composition.MentorFragments.MentoringProfile;
import com.ssafy.aicc.common.composition.MentorFragments.SettingsPatch;
import com.ssafy.aicc.common.composition.ProfileFragments.ArtworkProfile;
import com.ssafy.aicc.mentoring.internal.MentoringCounts;
import com.ssafy.aicc.mentoring.service.MentorSettingsStore;
import com.ssafy.aicc.common.composition.ProfileFragments.EvaluationProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.ProfileCard;
import com.ssafy.aicc.evaluation.profile.EvaluationProfileQuery;

/** app 단독: 각 모듈의 프로필 조각 조회를 같은 프로세스에서 부른다(내부 API 가 쓰는 것과 같은 클래스다) */
@Component
@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
class LocalProfileSources implements ProfileSources {

	private final com.ssafy.aicc.identity.profile.ProfileCardQuery cards;
	private final EvaluationProfileQuery evaluation;
	private final ArtworkProfileQuery artwork;
	private final MentorSettingsStore mentorSettings;
	private final MentoringCounts mentoringCounts;

	LocalProfileSources(com.ssafy.aicc.identity.profile.ProfileCardQuery cards, EvaluationProfileQuery evaluation,
			ArtworkProfileQuery artwork, MentorSettingsStore mentorSettings, MentoringCounts mentoringCounts) {
		this.cards = cards;
		this.evaluation = evaluation;
		this.artwork = artwork;
		this.mentorSettings = mentorSettings;
		this.mentoringCounts = mentoringCounts;
	}

	@Override
	public Optional<ProfileCard> card(long userId) {
		return cards.find(userId);
	}

	@Override
	public EvaluationProfile evaluation(long userId, int best) {
		return evaluation.find(userId, best);
	}

	@Override
	public boolean qualifiedByRecord(long userId) {
		return evaluation.qualifiedByRecord(userId);
	}

	@Override
	public ArtworkProfile artwork(long userId, int recent, List<Long> picked) {
		return artwork.find(userId, recent, picked);
	}

	@Override
	public MentoringProfile mentoring(long userId) {
		MentorSettingsStore.Settings saved = mentorSettings.find(userId);
		MentoringCounts.Counts counted = mentoringCounts.find(userId);
		return new MentoringProfile(counted.asked(), counted.answered(), saved.price(), saved.dailyLimit(),
				saved.optedOut());
	}

	@Override
	public MentoringProfile updateMentorSettings(long userId, SettingsPatch patch) {
		mentorSettings.update(userId, patch.price(), patch.dailyLimit(), patch.optedOut());
		return mentoring(userId);
	}
}
