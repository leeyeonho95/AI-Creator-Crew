package com.ssafy.aicc.admin.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.ssafy.aicc.common.composition.AdminFragments.AdminUser;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUserPage;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkOverview;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.CreatorWorks;
import com.ssafy.aicc.common.composition.AdminFragments.EvaluationStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.VoterStats;

/**
 * 관리자 화면 조각의 출처(결정 #37 §3). 같은 프로세스 구현(app 단독)과 내부 API 구현(MSA 스택)이 있고
 * {@code aicc.composition.remote.enabled} 가 고른다.
 *
 * <p>조각이 응답하지 않으면 {@code EXTERNAL_SERVICE_UNAVAILABLE} 를 던진다 — 조립하는 쪽이 그 칸을 비울지 503 을 낼지 정한다.
 */
public interface AdminSources {

	/** Identity. @param status 화면 상태로 거른다. null 이면 전부 */
	AdminUserPage users(String keyword, String status, int limit);

	/** Identity. 제재가 걸린 사람을 최근 판정 순으로 */
	AdminUserPage sanctioned(int limit);

	/** Identity. 없으면 빈 값 */
	Optional<AdminUser> user(long userId);

	/** Artwork. 작품이 없는 사람은 결과에 없다 */
	List<CreatorWorks> works(List<Long> userIds);

	/** Evaluation. 투표가 없는 사람은 결과에 없다 */
	List<VoterStats> voters(List<Long> userIds);

	ArtworkOverview artworkOverview(Instant since);

	long sessionsSince(Instant since);

	long generatesSince(Instant since);

	/** Artwork. @param styleId null 이면 전부 */
	List<ArtworkStyleStat> artworkStyles(Long styleId);

	/** Evaluation. @param styleId null 이면 기록이 있는 전부 */
	List<EvaluationStyleStat> evaluationStyles(Long styleId);

	/** Artwork 소유 쓰기. 화풍이 아니면 {@code RESOURCE_NOT_FOUND} */
	void setStyleActive(long styleId, boolean active);
}
