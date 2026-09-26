package com.ssafy.aicc.report.adapter;

import java.util.List;

import com.ssafy.aicc.common.composition.ReportFragments.ReportRating;
import com.ssafy.aicc.common.composition.ReportFragments.ReportWork;

/**
 * 작품 성적 리포트 조각의 출처(결정 #37 §6). 같은 프로세스 구현(app 단독)과 내부 API 구현(MSA 스택)이 있고
 * {@code aicc.composition.remote.enabled} 가 고른다. 조각이 응답하지 않으면 {@code EXTERNAL_SERVICE_UNAVAILABLE} 를 던진다.
 */
interface ReportSources {

	/** Artwork. 한 번에 {@code ReportFragments.MAX_WORKS} 개까지. 없는 번호는 빠진다 */
	List<ReportWork> works(List<Long> artworkIds);

	/** Evaluation */
	ReportRating rating(long artworkId);
}
