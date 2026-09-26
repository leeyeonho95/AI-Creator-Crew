package com.ssafy.aicc.studio.application;

import java.time.Instant;

/**
 * 작업 큐 발행. 메시지 계약의 정본은 `05_ML/worker/README.md` 2절이다.
 *
 * <p>호출은 <b>DB 커밋 뒤</b>에 한다. 커밋 전에 발행하면 롤백된 잡을 GPU가 태운다.
 */
public interface GpuJobPublisher {

	void publishGenerate(GenerateJobMessage message);

	/**
	 * @param deadlineAt 워커가 작업 시작 직전에 본다. 지났으면 GPU를 쓰지 않고 버린다 —
	 *                   터널이 끊겼다 붙어 밀린 메시지가 쏟아질 때의 유일한 방어선이다
	 * @param outputKey  저장 위치는 BE가 정한다. 재배달돼도 같은 키를 덮어써 멱등하다
	 * @param initKey    기준 그림의 저장 키. 고쳐가기가 아니면 빈 문자열이다 —
	 *                   05_ML 이 이 키로 MinIO 에서 직접 꺼낸다(b64 를 큐로 나르지 않는다)
	 */
	record GenerateJobMessage(
			String jobId,
			String outputKey,
			Instant deadlineAt,
			String prompt,
			String negativePrompt,
			String modelId,
			String aspect,
			int resolution,
			long seed,
			String initKey
	) {
	}
}
