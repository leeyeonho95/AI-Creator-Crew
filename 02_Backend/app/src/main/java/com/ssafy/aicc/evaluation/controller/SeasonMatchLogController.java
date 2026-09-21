package com.ssafy.aicc.evaluation.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.evaluation.application.SeasonMatchLogService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 시즌 경기 로그 내보내기(`-223` ②).
 *
 * <p>봉인된 시즌의 머클루트를 <b>누구든 다시 계산해서</b> 체인 값과 대조할 수 있게 하는 경로다.
 * 체인에 올라가는 것은 32바이트 하나뿐이라, 재계산하려면 원본 로그를 받아야 한다.
 *
 * <p><b>로그인을 요구하지 않는다.</b> 외부인이 우리를 못 믿어서 확인하는 자리인데 로그인을
 * 요구하면 앞뒤가 안 맞는다. 봉인을 막는 것은 {@code SEALER_ROLE} 키지 조회 권한이 아니므로,
 * 공개해도 봉인 권한과는 무관하다.
 *
 * <p>내부용을 따로 두지 않는다. 우리가 봉인할 때도 이 경로를 쓴다 — 같은 데이터를 두 경로로
 * 내보내면 둘이 어긋났을 때 루트 불일치로만 드러나서 원인을 찾기 어렵다.
 *
 * <p>응답은 JSON 봉투에 싸지 않고 CSV 본문 그대로다. 검증 CLI 가
 * {@code node verify.js --csv <파일>} 로 파일을 읽으므로, 받아서 그대로 저장하면 된다.
 */
@Tag(name = "Season", description = "시즌 경기 로그 공개 API")
@RestController
@RequestMapping("/api/seasons")
public class SeasonMatchLogController {

	private final SeasonMatchLogService matchLogService;

	public SeasonMatchLogController(SeasonMatchLogService matchLogService) {
		this.matchLogService = matchLogService;
	}

	/**
	 * 그 달 경기 로그를 CSV 로.
	 *
	 * <p>시즌 컬럼이 아직 없어 기간으로 자른다(`-223` ①). 시즌 테이블이 생기면
	 * {@code /api/seasons/{seasonId}/matches} 를 더하고 여기서 기간을 찾아 넘기면 된다 —
	 * 응답 모양은 그대로다.
	 *
	 * @param style 스타일 태그 id
	 * @param month {@code YYYY-MM} (KST). 없으면 이번 달
	 */
	@Operation(summary = "시즌 경기 로그 CSV (공개, 봉인·검증용)")
	@GetMapping(value = "/matches", produces = "text/csv; charset=UTF-8")
	public ResponseEntity<Resource> matches(
			@RequestParam long style,
			@RequestParam(required = false) String month
	) {
		byte[] csv = matchLogService.monthlyCsv(style, month).getBytes(StandardCharsets.UTF_8);

		ContentDisposition disposition = ContentDisposition.attachment()
				.filename(matchLogService.monthlyFileName(style, month), StandardCharsets.UTF_8)
				.build();

		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
				.contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
				.contentLength(csv.length)
				.body(new ByteArrayResource(csv));
	}
}
