package com.ssafy.aicc.studio.queue;

/**
 * 큐 왕복 한 번의 결과.
 *
 * @param replied   회신을 받았으면 true. 타임아웃이면 false이고 나머지는 비어 있다
 * @param jobId     보낸 작업 id. 워커가 `correlation_id`로 그대로 되돌려준다
 * @param status    워커가 준 값. `success` 또는 `error`
 * @param errorCode 실패 코드(`EXPIRED`·`TIMEOUT`·`SD_UNAVAILABLE` 등). 성공이면 null
 * @param message   실패 설명. 성공이면 null
 * @param elapsedMs 왕복에 걸린 시간. 우리가 잰 값이며 워커가 보고한 값과 다르다
 * @param result    `result` 본문을 그대로 담은 JSON. 실패면 null
 */
public record GpuProbeResult(
		boolean replied,
		String jobId,
		String status,
		String errorCode,
		String message,
		long elapsedMs,
		Object result
) {

	public static GpuProbeResult timedOut(String jobId, long elapsedMs) {
		return new GpuProbeResult(false, jobId, null, null, null, elapsedMs, null);
	}

	public boolean succeeded() {
		return replied && "success".equals(status);
	}
}
