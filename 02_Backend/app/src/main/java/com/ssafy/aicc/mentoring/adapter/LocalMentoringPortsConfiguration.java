package com.ssafy.aicc.mentoring.adapter;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ssafy.aicc.artwork.internal.ArtworkSummaryQuery;
import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.common.composition.MentorFragments.CreatorDetail;
import com.ssafy.aicc.evaluation.mentor.MentorDirectoryQuery;
import com.ssafy.aicc.identity.service.IdentityUsers;
import com.ssafy.aicc.mentoring.port.MentorEvaluation;
import com.ssafy.aicc.mentoring.port.MentoringAccounts;
import com.ssafy.aicc.mentoring.port.MentoringArtworks;
import com.ssafy.aicc.mentoring.port.MentoringImageUrls;

/**
 * app 이 Mentoring 모듈을 함께 실행할 때(app 단독)의 포트 구현 — 같은 프로세스의 Identity·Evaluation·Artwork 를 부른다. 결과는
 * mentoring-service 의 내부 API 구현과 같다(6단계 정책 2). mentoring-service 는 {@code aicc.mentoring.remote.enabled} 로 원격 구현을
 * 쓴다.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "aicc.mentoring.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
class LocalMentoringPortsConfiguration {

	/** 계정 확인은 app 의 {@link IdentityUsers} 를 탄다 — MSA 스택이면 그쪽이 Identity 내부 API 로 간다 */
	@Bean
	MentoringAccounts localMentoringAccounts(IdentityUsers users) {
		return userId -> new MentoringAccounts.Account(userId, users.findActiveUser(userId).walletAddress());
	}

	@Bean
	MentorEvaluation localMentorEvaluation(MentorDirectoryQuery query) {
		return new MentorEvaluation() {
			@Override
			public List<Long> qualifiedCreators(Long styleTagId) {
				return query.qualifiedCreators(styleTagId);
			}

			@Override
			public List<CreatorDetail> details(
					List<Long> creatorIds, long viewerId, Long styleTagId, int perCreator, boolean badges) {
				return query.details(creatorIds, viewerId, styleTagId, perCreator, badges);
			}
		};
	}

	@Bean
	MentoringArtworks localMentoringArtworks(ArtworkSummaryQuery summaries) {
		return artworkIds -> summaries.find(artworkIds).stream()
				.collect(Collectors.toMap(summary -> Long.parseLong(summary.artworkId()),
						summary -> new MentoringArtworks.Artwork(Long.parseLong(summary.artworkId()),
								summary.thumbObjectKey() != null ? summary.thumbObjectKey() : summary.imageObjectKey(),
								summary.width(), summary.height()),
						(a, b) -> a));
	}

	@Bean
	MentoringImageUrls localMentoringImageUrls(ArtworkImageUrlResolver resolver) {
		return objectKey -> objectKey == null || objectKey.isBlank() ? null : resolver.resolve(objectKey);
	}
}
