package com.ssafy.aicc.studio.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;

import com.ssafy.aicc.studio.application.GpuJobResult;
import com.ssafy.aicc.studio.application.StudioResultService;

import tools.jackson.databind.ObjectMapper;

/**
 * `gpu_result_queue` 메시지 해석(계약: `05_ML/worker/README.md` 4절).
 *
 * <p>브로커는 띄우지 않는다. 진짜 왕복은 GPU 워커가 있어야 확인되고 CI에는 없다. 여기서 지키는
 * 것은 <b>워커가 실제로 보내는 모양을 우리가 읽어내는가</b>다 — 필드 하나를 놓치면 성공한 생성이
 * 조용히 실패로 기록된다.
 */
class StudioResultListenerTests {

	private StudioResultService resultService;
	private StudioResultListener listener;

	@BeforeEach
	void setUp() {
		resultService = mock(StudioResultService.class);
		listener = new StudioResultListener(resultService, new ObjectMapper());
	}

	/** README 4절과 설계 문서 3절이 적어 둔 성공 회신 그대로다. */
	@Test
	void readsTheSuccessReplyTheWorkerSends() {
		UUID jobId = UUID.randomUUID();
		listener.onResult(bytes("""
				{
				  "job_id": "%s",
				  "type": "image.generate",
				  "status": "success",
				  "result": {
				    "images": [{ "object_key": "works/42/x.png",
				                 "width": 1344, "height": 768, "bytes": 305251, "seed": 42 }],
				    "model": "stabilityai/stable-diffusion-xl-base-1.0",
				    "stored": true, "elapsed_ms": 8612
				  },
				  "error_code": null, "message": null, "elapsed_ms": 8612
				}
				""".formatted(jobId)));

		GpuJobResult result = captured();
		assertThat(result.jobId()).isEqualTo(jobId);
		assertThat(result.success()).isTrue();
		assertThat(result.objectKey()).isEqualTo("works/42/x.png");
		assertThat(result.width()).isEqualTo(1344);
		assertThat(result.height()).isEqualTo(768);
		// seed 를 그대로 다시 넣으면 재현된다. 놓치면 그 기능이 사라진다.
		assertThat(result.seed()).isEqualTo(42L);
		assertThat(result.elapsedMs()).isEqualTo(8612);
	}

	/** 실패 회신은 `result` 가 null이다. images 를 찾다가 터지면 안 된다. */
	@Test
	void readsTheErrorReplyWithoutAResultBody() {
		UUID jobId = UUID.randomUUID();
		listener.onResult(bytes("""
				{"job_id":"%s","type":"image.generate","status":"error","result":null,
				 "error_code":"SD_UNAVAILABLE","message":"생성 서버가 안 떴습니다","elapsed_ms":3}
				""".formatted(jobId)));

		GpuJobResult result = captured();
		assertThat(result.success()).isFalse();
		assertThat(result.errorCode()).isEqualTo("SD_UNAVAILABLE");
		assertThat(result.message()).isEqualTo("생성 서버가 안 떴습니다");
		assertThat(result.objectKey()).isNull();
		assertThat(result.width()).isNull();
	}

	/** 워커가 데드라인을 보고 버린 것. 리퍼가 이미 처리했을 수 있지만 우리도 받아야 한다. */
	@Test
	void readsTheExpiredReply() {
		UUID jobId = UUID.randomUUID();
		listener.onResult(bytes("""
				{"job_id":"%s","type":"image.generate","status":"error","result":null,
				 "error_code":"EXPIRED","message":"데드라인이 지난 작업입니다","elapsed_ms":0}
				""".formatted(jobId)));

		assertThat(captured().errorCode()).isEqualTo("EXPIRED");
	}

	/** `status` 가 success 가 아니면 전부 실패다. 워커는 둘만 보낸다. */
	@Test
	void treatsAnythingButSuccessAsFailure() {
		listener.onResult(bytes("""
				{"job_id":"%s","status":"queued","result":null,"error_code":null}
				""".formatted(UUID.randomUUID())));

		assertThat(captured().success()).isFalse();
	}

	/** images 가 빈 배열인 성공 회신. 치수를 못 구하므로 null로 넘기고 뒤에서 판단한다. */
	@Test
	void survivesASuccessReplyWithNoImages() {
		listener.onResult(bytes("""
				{"job_id":"%s","status":"success","result":{"images":[],"stored":false},"error_code":null}
				""".formatted(UUID.randomUUID())));

		GpuJobResult result = captured();
		assertThat(result.success()).isTrue();
		assertThat(result.objectKey()).isNull();
		assertThat(result.width()).isNull();
	}

	/**
	 * 읽을 수 없는 메시지는 되돌리지 않고 버린다. requeue 하면 같은 메시지가 영원히 돌며
	 * 결과 큐를 막는다.
	 */
	@Test
	void rejectsUnreadableMessagesWithoutRequeue() {
		assertThatThrownBy(() -> listener.onResult(bytes("not json at all")))
				.isInstanceOf(AmqpRejectAndDontRequeueException.class);
		assertThatThrownBy(() -> listener.onResult(bytes("{\"status\":\"success\"}")))
				.isInstanceOf(AmqpRejectAndDontRequeueException.class);
		assertThatThrownBy(() -> listener.onResult(bytes("{\"job_id\":\"not-a-uuid\"}")))
				.isInstanceOf(AmqpRejectAndDontRequeueException.class);

		verify(resultService, never()).apply(org.mockito.ArgumentMatchers.any());
	}

	private GpuJobResult captured() {
		ArgumentCaptor<GpuJobResult> captor = ArgumentCaptor.forClass(GpuJobResult.class);
		verify(resultService).apply(captor.capture());
		return captor.getValue();
	}

	private static byte[] bytes(String json) {
		return json.getBytes(StandardCharsets.UTF_8);
	}
}
