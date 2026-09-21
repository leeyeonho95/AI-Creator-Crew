package com.ssafy.aicc.studio.application;

/**
 * 폴링 응답(프론트 `GenerateJobSchema`). `status` 로 갈라지는 discriminated union 이라
 * 셋 중 하나만 나간다 — 남는 필드를 null로 채워 보내면 zod 파싱이 깨진다.
 */
public sealed interface StudioJobView {

	/**
	 * @param progress 0~100 <b>정수</b>. 화면이 {@code width: ${progress}%} 로 그대로 쓴다
	 *                 (`Canvas.tsx`). 0~1 소수로 주면 막대가 1%에 붙는다
	 * @param etaSec   추정을 넘겼으면 null. 화면이 「약 N초」를 숨긴다
	 */
	record Running(int progress, Integer etaSec) implements StudioJobView {
	}

	record Done(String workId, String mediumUrl, int width, int height) implements StudioJobView {
	}

	/**
	 * @param refunded 홀드가 풀렸는지. 사용자가 제일 먼저 묻는 것이라 화면은 이것만 읽는다
	 */
	record Failed(String code, boolean refunded) implements StudioJobView {
	}
}
