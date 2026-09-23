package com.ssafy.aicc.evaluation.application;

import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.application.SeasonMatchLogSource.SeasonMatch;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;

/**
 * 시즌 경기 로그를 CSV 로 내보낸다(`-223` ②).
 *
 * <p><b>이것이 우리 서버를 안 거치는 유일한 경로다.</b> 시즌이 끝나면 경기 로그 전체를 머클루트
 * 한 건으로 압축해 체인에 봉인하는데, 체인에 올라가는 것은 32바이트뿐이다. 누구든 같은 로그를
 * 받아 다시 계산해서 체인 값과 대조할 수 있어야 「운영자가 집계에 손댔는지」를 남이 확인할 수
 * 있다. 없으면 레이팅이 멘토 자격의 근거로 성립하지 않는다.
 *
 * <p><b>로그인을 요구하지 않는다.</b> 외부인이 우리를 못 믿어서 확인하는 자리인데 로그인을
 * 요구하면 앞뒤가 안 맞는다. 봉인을 막는 것은 {@code SEALER_ROLE} 키지 조회 권한이 아니다.
 *
 * <p><b>시즌 컬럼이 아직 없어 기간으로 자른다.</b> `-223` ①이 남아 있다. 시즌 테이블이 생기면
 * 경로는 그대로 두고 여기서 기간을 찾아 넘기도록만 바꾸면 된다.
 */
@Service
public class SeasonMatchLogService {

	/** 검증 CLI(`verify/lib/csv.js`)가 한 글자씩 대조하는 헤더. 순서를 바꾸면 검증이 깨진다. */
	public static final String CSV_HEADER = "match_id,work_a,work_b,choice,voted_at";

	private static final char LF = '\n';

	private final SeasonMatchLogSource matchLogSource;
	private final StyleCatalog styleCatalog;

	public SeasonMatchLogService(SeasonMatchLogSource matchLogSource, StyleCatalog styleCatalog) {
		this.matchLogSource = matchLogSource;
		this.styleCatalog = styleCatalog;
	}

	/**
	 * 그 달 경기 로그를 CSV 문자열로.
	 *
	 * <p>줄바꿈은 {@code LF}만 쓴다. 파서가 CRLF 도 받아주지만, 내보내는 쪽이 한 가지로 고정하는
	 * 편이 낫다 — 봉인한 파일과 나중에 받은 파일이 바이트로 같아야 이야기가 단순해진다.
	 *
	 * @param month {@code YYYY-MM} (KST). null 이면 이번 달
	 */
	@Transactional(readOnly = true)
	public String monthlyCsv(long styleTagId, String month) {
		if (!styleCatalog.isActiveStyle(styleTagId)) {
			throw new BusinessException(EvaluationErrorCode.STYLE_NOT_FOUND);
		}
		YearMonth target = requireMonth(month);
		Instant from = target.atDay(1).atStartOfDay(MonthlyRankingService.ZONE).toInstant();
		Instant to = target.plusMonths(1).atDay(1).atStartOfDay(MonthlyRankingService.ZONE).toInstant();

		return toCsv(matchLogSource.findMatches(styleTagId, from, to));
	}

	/** 내려받을 때 쓸 파일 이름. 봉인 스크립트에 그대로 넘기는 값이라 예측 가능해야 한다. */
	public String monthlyFileName(long styleTagId, String month) {
		return "season-style%d-%s.csv".formatted(styleTagId, requireMonth(month));
	}

	static String toCsv(List<SeasonMatch> matches) {
		StringBuilder csv = new StringBuilder(CSV_HEADER.length() + matches.size() * 40);
		csv.append(CSV_HEADER).append(LF);
		for (SeasonMatch match : matches) {
			csv.append(match.matchId()).append(',')
					.append(match.workA()).append(',')
					.append(match.workB()).append(',')
					.append(match.choice()).append(',')
					.append(match.votedAtEpochSecond()).append(LF);
		}
		return csv.toString();
	}

	private static YearMonth requireMonth(String month) {
		if (month == null || month.isBlank()) {
			return YearMonth.now(MonthlyRankingService.ZONE);
		}
		try {
			return YearMonth.parse(month.trim());
		} catch (DateTimeParseException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "month 는 YYYY-MM 형식이어야 합니다.");
		}
	}
}
