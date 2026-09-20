package com.ssafy.aicc.studio.dev;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.studio.adapter.GpuQueueProbe;
import com.ssafy.aicc.studio.queue.GpuJobType;
import com.ssafy.aicc.studio.queue.GpuProbeResult;

/**
 * GPU 서버와 큐로 한 번 왕복해 보는 로컬 확인용 엔드포인트.
 *
 * <p>{@code @Profile("local")}이다. 배포 스택은 `prod` 프로필로 뜨므로(06_Infra compose)
 * 서버에는 이 핸들러가 아예 없다. 큐에 발행하는 경로를 열어 두는 것이므로 로컬에만 둔다.
 *
 * <p>업무 API가 아니다. 생성 요청(`POST /api/studio/generate`)은 토큰 홀드와 정산이 걸려
 * 있어 별도 작업이고, 이 컨트롤러는 그 전에 <b>선이 통하는지</b>만 본다.
 */
@Profile("local")
@RestController
@RequestMapping("/dev/studio")
class LocalGpuProbeController {

	private final GpuQueueProbe probe;
	private final JdbcClient jdbc;

	LocalGpuProbeController(GpuQueueProbe probe, JdbcClient jdbc) {
		this.probe = probe;
		this.jdbc = jdbc;
	}

	/** 왕복이 되는지. 터널·브로커·워커·AI 서버 네 구간을 한 번에 본다. */
	@GetMapping("/ping")
	Map<String, Object> ping() {
		return describe(probe.roundTrip(GpuJobType.HEALTH, Map.of()));
	}

	/**
	 * AI 레지스트리 카탈로그를 큐로 받아 `studio_models` 시드와 대조한다.
	 *
	 * <p>표가 두 곳에 있어서 필요하다. 한쪽만 고치면 화면 단가와 실제 과금이 갈리는데,
	 * 지금은 그것을 알아챌 방법이 사람 눈밖에 없다.
	 *
	 * <p>{@code isActive}는 대조하지 않는다. AI 쪽은 가중치가 디스크에 있는지를 뜻하고
	 * 우리 쪽은 노출 여부를 사람이 끄고 켜는 운영 레버다 — 다른 값인 것이 정상이다.
	 * 대신 가중치가 없는데 우리가 켜 둔 모델은 따로 알려준다. 목록에는 뜨고 생성만 실패한다.
	 */
	@GetMapping("/models-diff")
	Map<String, Object> modelsDiff() {
		GpuProbeResult result = probe.roundTrip(GpuJobType.MODELS, Map.of());
		Map<String, Object> response = describe(result);
		if (!result.succeeded() || !(result.result() instanceof List<?> catalog)) {
			return response;
		}

		Map<String, Map<String, Object>> ours = seeded();
		List<String> differences = new ArrayList<>();
		List<String> notReady = new ArrayList<>();
		for (Object entry : catalog) {
			if (!(entry instanceof Map<?, ?> model)) {
				continue;
			}
			String id = String.valueOf(model.get("id"));
			Map<String, Object> seeded = ours.remove(id);
			if (seeded == null) {
				differences.add(id + ": AI 서버에만 있다 — studio_models 에 시드가 없다");
				continue;
			}
			compare(differences, id, "name", seeded.get("name"), model.get("name"));
			compare(differences, id, "priceToken", seeded.get("priceToken"), model.get("priceToken"));
			compare(differences, id, "sortOrder", seeded.get("sortOrder"), model.get("sortOrder"));
			compare(differences, id, "aspects", seeded.get("aspects"), model.get("aspects"));
			compare(differences, id, "resolutions", seeded.get("resolutions"), model.get("resolutions"));
			if (Boolean.FALSE.equals(model.get("isActive")) && Boolean.TRUE.equals(seeded.get("isActive"))) {
				notReady.add(id);
			}
		}
		ours.keySet().forEach(id ->
				differences.add(id + ": studio_models 에만 있다 — AI 레지스트리에 없는 모델이다"));

		response.put("matches", differences.isEmpty());
		response.put("differences", differences);
		response.put("activeButWeightsMissing", notReady);
		return response;
	}

	private static void compare(List<String> differences, String id, String field, Object ours, Object theirs) {
		if (!String.valueOf(ours).equals(String.valueOf(theirs))) {
			differences.add("%s.%s: studio_models=%s, AI=%s".formatted(id, field, ours, theirs));
		}
	}

	/** 시드 전체. 비활성 행도 본다 — 대조에서 빠지면 어긋난 줄 모른다. */
	private Map<String, Map<String, Object>> seeded() {
		Map<String, Map<String, Object>> rows = new LinkedHashMap<>();
		jdbc.sql("""
				SELECT id, display_name, price_token, sort_order, is_active, aspects, resolutions
				FROM studio_models
				ORDER BY sort_order, id
				""")
				.query((resultSet, index) -> {
					Map<String, Object> row = new LinkedHashMap<>();
					row.put("name", resultSet.getString("display_name"));
					row.put("priceToken", resultSet.getInt("price_token"));
					row.put("sortOrder", resultSet.getInt("sort_order"));
					row.put("isActive", resultSet.getBoolean("is_active"));
					row.put("aspects", Arrays.asList((Object[]) resultSet.getArray("aspects").getArray()));
					row.put("resolutions", Arrays.asList((Object[]) resultSet.getArray("resolutions").getArray()));
					rows.put(resultSet.getString("id"), row);
					return row;
				})
				.list();
		return rows;
	}

	private static Map<String, Object> describe(GpuProbeResult result) {
		Map<String, Object> response = new LinkedHashMap<>();
		response.put("replied", result.replied());
		response.put("jobId", result.jobId());
		response.put("elapsedMs", result.elapsedMs());
		if (!result.replied()) {
			// 큐에는 들어갔지만 아무도 꺼내지 않았거나 회신이 늦었다. 어느 구간인지는
			// 브로커의 gpu_queue 적재량을 보면 갈린다 — 쌓여 있으면 워커·터널 쪽이다.
			response.put("hint", "응답 대기 시간을 넘겼다. 워커가 떠 있는지와 터널을 확인한다");
			return response;
		}
		response.put("status", result.status());
		response.put("errorCode", result.errorCode());
		response.put("message", result.message());
		response.put("result", result.result());
		return response;
	}
}
