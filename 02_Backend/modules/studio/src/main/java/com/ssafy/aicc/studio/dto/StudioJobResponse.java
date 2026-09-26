package com.ssafy.aicc.studio.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.ssafy.aicc.studio.application.StudioJobView;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 폴링 응답(프론트 `GenerateJobSchema`). `status` 로 갈라지는 discriminated union 이다.
 *
 * <p><b>필드 하나짜리 record 세 개로 나눈다.</b> 한 record 에 모아 두고 null 을 감추는 방식은
 * 쓸 수 없다 — 프론트의 `etaSec` 은 {@code z.number().nullable()} 이라 <b>키가 있고 값이 null</b>
 * 이어야 하는데, {@code @JsonInclude(NON_NULL)} 은 키째로 지워 zod 가 "Required" 로 실패한다.
 * 추정 시간을 넘긴 잡(흔하다)마다 화면이 「약 undefined초」를 그리게 된다.
 *
 * <p>판별자 {@code status} 는 record 컴포넌트가 아니라 메서드다. record 는 컴포넌트만
 * 직렬화되므로 {@code @JsonProperty} 를 붙이지 않으면 <b>키가 통째로 빠진다</b>.
 */
public sealed interface StudioJobResponse {

	static StudioJobResponse from(StudioJobView view) {
		return switch (view) {
			case StudioJobView.Running running -> new Running(running.progress(), running.etaSec());
			case StudioJobView.Done done ->
					new Done(done.workId(), done.mediumUrl(), done.width(), done.height());
			case StudioJobView.Failed failed -> new Failed(failed.code(), failed.refunded());
		};
	}

	/**
	 * @param progress 0~100 정수. 화면이 {@code width: ${progress}%} 로 그대로 쓴다
	 * @param etaSec   추정을 넘기면 null. <b>키는 남는다</b>
	 */
	record Running(
			@Schema(description = "0~100 정수", example = "35") int progress,
			@Schema(description = "남은 예상 시간(초). 추정을 넘기면 null", example = "6", nullable = true)
			Integer etaSec
	) implements StudioJobResponse {

		@JsonProperty("status")
		@Schema(description = "고정값 running", example = "running")
		public String status() {
			return "running";
		}
	}

	record Done(
			@Schema(description = "만들어진 작품 id", example = "42") String workId,
			@Schema(description = "열람용 presigned URL. 갤러리보다 긴 TTL을 쓴다") String mediumUrl,
			int width,
			int height
	) implements StudioJobResponse {

		@JsonProperty("status")
		@Schema(description = "고정값 done", example = "done")
		public String status() {
			return "done";
		}
	}

	/**
	 * @param refunded 홀드가 풀렸는지. 사용자가 제일 먼저 묻는 것이라 화면은 이것만 읽는다
	 */
	record Failed(
			@Schema(description = "실패 코드. 운영·로그용이며 화면은 refunded 만 읽는다",
					example = "GEN_TIMEOUT") String code,
			boolean refunded
	) implements StudioJobResponse {

		@JsonProperty("status")
		@Schema(description = "고정값 failed", example = "failed")
		public String status() {
			return "failed";
		}
	}
}
