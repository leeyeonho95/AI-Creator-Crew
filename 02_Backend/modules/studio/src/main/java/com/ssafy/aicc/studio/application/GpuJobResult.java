package com.ssafy.aicc.studio.application;

import java.util.UUID;

/**
 * 워커가 `gpu_result_queue` 로 돌려준 결과(계약: `05_ML/worker/README.md` 4절).
 * JSON 파싱은 app의 리스너가 하고, 이 모듈은 값만 본다.
 *
 * @param objectKey `result.images[0].object_key`. 워커는 URL을 주지 않는다 — presigned URL은
 *                  서명에 host가 들어가는데 GPU는 MinIO를 터널로 봐서 그 주소로 서명하면
 *                  받는 쪽에서 안 열린다. URL은 화면 수명을 아는 Spring이 만든다
 * @param seed      실제로 쓴 값. 그대로 다시 넣으면 재현된다
 */
public record GpuJobResult(
		UUID jobId,
		boolean success,
		String errorCode,
		String message,
		String objectKey,
		Integer width,
		Integer height,
		Long seed,
		Integer elapsedMs
) {
}
