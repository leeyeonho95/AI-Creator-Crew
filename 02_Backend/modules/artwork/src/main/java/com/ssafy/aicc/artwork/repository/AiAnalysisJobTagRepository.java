package com.ssafy.aicc.artwork.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.artwork.domain.AiAnalysisJobTag;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobTagId;

public interface AiAnalysisJobTagRepository extends JpaRepository<AiAnalysisJobTag, AiAnalysisJobTagId> {

	/**
	 * 한 잡이 붙인 태그와 확신도.
	 *
	 * <p>등록 화면이 「이 화풍을 얼마나 확신하나」를 보여주는 데 쓴다. {@code artwork_tags} 에는
	 * 확신도를 안 적는다 — 사람이 직접 고친 태그와 AI 가 붙인 태그가 같은 표에 섞이는데,
	 * 사람이 고른 것에 확신도를 붙일 수 없기 때문이다.
	 */
	java.util.List<AiAnalysisJobTag> findAllByAnalysisJobId(Long analysisJobId);
}
