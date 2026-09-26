package com.ssafy.aicc.admin.adapter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.service.AdminSources;
import com.ssafy.aicc.admin.service.AdminStyleQuery;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.EvaluationStyleStat;

/**
 * 화풍 운영 지표를 조각에서 조립한다(결정 #37 §3.3). 화풍 목록·작품 수·AI 정확도는 Artwork, 매치 수·평균 레이팅은 Evaluation 이 준다.
 */
@Component
class ComposedAdminStyleQuery implements AdminStyleQuery {

	private static final Logger log = LoggerFactory.getLogger(ComposedAdminStyleQuery.class);

	private final AdminSources sources;

	ComposedAdminStyleQuery(AdminSources sources) {
		this.sources = sources;
	}

	@Override
	public Styles findAll() {
		return compose(sources.artworkStyles(null), null);
	}

	@Override
	public Optional<Styles> findOne(long styleId) {
		Styles styles = compose(sources.artworkStyles(styleId), styleId);
		return styles.rows().isEmpty() ? Optional.empty() : Optional.of(styles);
	}

	private Styles compose(List<ArtworkStyleStat> styles, Long styleId) {
		Map<Long, EvaluationStyleStat> evaluation;
		List<String> unavailable;
		try {
			evaluation = sources.evaluationStyles(styleId).stream()
					.collect(Collectors.toMap(EvaluationStyleStat::styleId, Function.identity(), (a, b) -> a));
			unavailable = List.of();
		} catch (RuntimeException failure) {
			log.warn("화풍 지표의 Evaluation 조각이 응답하지 않아 매치·레이팅을 비운다 error={}", failure.toString());
			evaluation = Map.of();
			unavailable = List.of("EVALUATION");
		}
		Map<Long, EvaluationStyleStat> ratings = evaluation;
		List<String> unavailableFinal = unavailable;
		List<Row> rows = styles.stream().map(style -> {
			EvaluationStyleStat stat = ratings.get(style.styleId());
			// Evaluation 조각이 빠졌으면 null — 0 으로 지어내지 않는다
			boolean missing = !unavailableFinal.isEmpty();
			return new Row(style.styleId(), style.displayName(), style.works(),
					missing ? null : stat == null ? 0L : stat.matches(),
					missing ? null : stat == null ? 0L : points(stat.avgRatingMilli()),
					accuracy(style.aiTotal(), style.aiHit()), 0L, style.active());
		}).toList();
		return new Styles(rows, unavailable);
	}

	/** 1/1000 단위 저장값을 점수로 절단한다. 랭킹 화면이 쓰는 규칙과 같다 */
	private static long points(Double milli) {
		return milli == null ? 0L
				: BigDecimal.valueOf(milli).divide(BigDecimal.valueOf(1000), 0, RoundingMode.DOWN).longValue();
	}

	/** 분석 결과가 하나도 없으면 null 이다. 0 은 「전부 틀렸다」는 뜻이라 쓸 수 없다 */
	private static Double accuracy(long total, long hit) {
		return total == 0 ? null : BigDecimal.valueOf(hit)
				.divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
				.doubleValue();
	}
}
