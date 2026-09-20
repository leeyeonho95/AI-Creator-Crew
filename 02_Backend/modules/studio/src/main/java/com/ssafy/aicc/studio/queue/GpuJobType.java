package com.ssafy.aicc.studio.queue;

/**
 * 작업 큐가 받는 종류. 정본은 `05_ML/worker/routes.py`의 `ROUTES`이고 그 표가 곧 타입
 * 레지스트리다. 여기에는 지금 쓰는 것만 둔다 — 모르는 값을 보내면 워커가
 * `UNSUPPORTED_TYPE`으로 회신한다.
 */
public final class GpuJobType {

	/** 프롬프트 → 이미지 → MinIO. AI 서버의 `POST /generate`로 간다. */
	public static final String GENERATE = "image.generate";

	/** 살아 있는지. AI 서버의 `GET /health`로 간다. */
	public static final String HEALTH = "ops.health";

	/** 생성 모델 카탈로그. AI 서버의 `GET /models`로 가고, 가중치 준비 여부까지 온다. */
	public static final String MODELS = "meta.models";

	private GpuJobType() {
	}
}
