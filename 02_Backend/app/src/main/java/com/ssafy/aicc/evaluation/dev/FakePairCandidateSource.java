package com.ssafy.aicc.evaluation.dev;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.pairing.PairCandidate;
import com.ssafy.aicc.evaluation.pairing.PairCandidateSource;

/**
 * local 프로필 전용 가짜 후보. artwork 테이블이 머지되기 전까지 검증 페이지가 쓴다.
 * 작품 40개, 창작자 8명(1~8), Rating 800~1800점, 경기 수 0~60을 고정 분포로 만들어 결과가 재현된다.
 * 커밋 5번에서 실제 `JdbcPairCandidateSource`가 들어오면 이 클래스는 제거한다.
 */
@Profile("local")
@Component
public class FakePairCandidateSource implements PairCandidateSource {

	static final int WORK_COUNT = 40;
	static final int CREATOR_COUNT = 8;
	private static final Instant BASE = Instant.parse("2026-09-01T00:00:00Z");

	private final List<PairCandidate> candidates;

	public FakePairCandidateSource() {
		List<PairCandidate> list = new ArrayList<>(WORK_COUNT);
		for (int index = 0; index < WORK_COUNT; index++) {
			long ratingPoints = 800 + (index * 997L) % 1_001;
			long matchCount = (index * 7L) % 61;
			list.add(new PairCandidate(
					index + 1L,
					index % CREATOR_COUNT + 1L,
					ratingPoints * 1_000L,
					matchCount,
					BASE.plus(Duration.ofDays(index % 45))
			));
		}
		this.candidates = List.copyOf(list);
	}

	@Override
	public List<PairCandidate> candidates(long styleTagId) {
		return candidates;
	}
}
