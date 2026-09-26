package com.ssafy.aicc.admin.adapter;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.service.AdminSources;
import com.ssafy.aicc.artwork.admin.ArtworkAdminStatsQuery;
import com.ssafy.aicc.artwork.service.StyleActivationService;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUser;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUserPage;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkOverview;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.CreatorWorks;
import com.ssafy.aicc.common.composition.AdminFragments.EvaluationStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.VoterStats;
import com.ssafy.aicc.evaluation.admin.EvaluationAdminStatsQuery;
import com.ssafy.aicc.identity.admin.AdminUserDirectoryQuery;
import com.ssafy.aicc.studio.internal.StudioAdminOverviewQuery;

/** app 단독: 각 모듈의 조각 조회를 같은 프로세스에서 부른다(내부 API 가 쓰는 것과 같은 클래스다) */
@Component
@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
class LocalAdminSources implements AdminSources {

	private final AdminUserDirectoryQuery directory;
	private final ArtworkAdminStatsQuery artwork;
	private final EvaluationAdminStatsQuery evaluation;
	private final StudioAdminOverviewQuery studio;
	private final StyleActivationService styles;

	LocalAdminSources(AdminUserDirectoryQuery directory, ArtworkAdminStatsQuery artwork,
			EvaluationAdminStatsQuery evaluation, StudioAdminOverviewQuery studio, StyleActivationService styles) {
		this.directory = directory;
		this.artwork = artwork;
		this.evaluation = evaluation;
		this.studio = studio;
		this.styles = styles;
	}

	@Override
	public AdminUserPage users(String keyword, String status, int limit) {
		return directory.find(keyword, status, limit);
	}

	@Override
	public AdminUserPage sanctioned(int limit) {
		return directory.sanctioned(limit);
	}

	@Override
	public Optional<AdminUser> user(long userId) {
		return directory.findOne(userId);
	}

	@Override
	public List<CreatorWorks> works(List<Long> userIds) {
		return artwork.works(userIds);
	}

	@Override
	public List<VoterStats> voters(List<Long> userIds) {
		return evaluation.voters(userIds);
	}

	@Override
	public ArtworkOverview artworkOverview(Instant since) {
		return artwork.overview(since);
	}

	@Override
	public long sessionsSince(Instant since) {
		return evaluation.sessionsSince(since);
	}

	@Override
	public long generatesSince(Instant since) {
		return studio.generatesSince(since);
	}

	@Override
	public List<ArtworkStyleStat> artworkStyles(Long styleId) {
		return styleId == null ? artwork.styles() : artwork.style(styleId);
	}

	@Override
	public List<EvaluationStyleStat> evaluationStyles(Long styleId) {
		return evaluation.styles(styleId);
	}

	@Override
	public void setStyleActive(long styleId, boolean active) {
		styles.setActive(styleId, active);
	}
}
