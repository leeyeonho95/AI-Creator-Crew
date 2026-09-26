package com.ssafy.aicc.report.adapter;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;

import com.ssafy.aicc.artwork.report.ArtworkReportQuery;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.ReportFragments.ReportRating;
import com.ssafy.aicc.common.composition.ReportFragments.ReportWork;
import com.ssafy.aicc.common.composition.ReportFragments.ReportWorkIds;
import com.ssafy.aicc.common.composition.ReportFragments.ReportWorks;
import com.ssafy.aicc.composition.CompositionCalls;
import com.ssafy.aicc.composition.CompositionRemoteClients;
import com.ssafy.aicc.evaluation.report.EvaluationReportQuery;

/** 리포트 조각 출처. app 단독이면 모듈 조회를 같은 프로세스에서, MSA 스택이면 내부 API 로 부른다(결정 #37 §6) */
@Configuration
class ReportSourceConfiguration {

	private static final ParameterizedTypeReference<ApiResponse<ReportWorks>> WORKS = new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<ReportRating>> RATING =
			new ParameterizedTypeReference<>() {};

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
	ReportSources localReportSources(ArtworkReportQuery artwork, EvaluationReportQuery evaluation) {
		return new ReportSources() {
			@Override
			public List<ReportWork> works(List<Long> artworkIds) {
				return artwork.find(artworkIds);
			}

			@Override
			public ReportRating rating(long artworkId) {
				return evaluation.find(artworkId);
			}
		};
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "true")
	ReportSources remoteReportSources(CompositionRemoteClients clients) {
		return new ReportSources() {
			@Override
			public List<ReportWork> works(List<Long> artworkIds) {
				return CompositionCalls.post(clients.artwork(), "/internal/v1/artworks/report-works:batch-get",
						new ReportWorkIds(artworkIds), WORKS).items();
			}

			@Override
			public ReportRating rating(long artworkId) {
				return CompositionCalls.get(clients.evaluation(), "/internal/v1/evaluation/artworks/{id}/report", RATING,
						artworkId);
			}
		};
	}
}
