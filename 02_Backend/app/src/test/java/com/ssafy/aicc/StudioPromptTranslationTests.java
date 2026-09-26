package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ssafy.aicc.studio.application.GpuJobPublisher;
import com.ssafy.aicc.studio.application.PromptTranslationPort;
import com.ssafy.aicc.studio.application.StudioGenerateCommand;
import com.ssafy.aicc.studio.application.StudioGenerateService;

/**
 * 한국어 프롬프트를 영어로 옮겨 큐에 싣는지.
 *
 * <p><b>이게 없어서 생긴 일.</b> SDXL 의 텍스트 인코더는 영어 전용이라 한글 토큰이 잡음이
 * 된다. 「딸기 먹는 귀여운 곰돌이」로 만든 그림을 CLIP 이 「인물·프로필 · 노인 · 어린이」로
 * 읽었다 — 사용자가 쓴 것과 아무 상관 없는 그림이 15건 내내 나오고 있었다.
 *
 * <p>큐 계약도 같은 말을 한다({@code 05_ML/worker/README.md} §5):
 * 「{@code prompt} 는 <b>영어</b>다. 한국어는 {@code coach.*} 가 먼저 옮긴다」.
 *
 * <p>보는 것은 <b>큐에 실린 값</b>이다. DB 에 무엇이 남는지가 아니라 GPU 가 받는 문자열이
 * 영어여야 그림이 맞게 나온다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		// 리퍼가 시험 중에 돌면 방금 만든 잡을 EXPIRED 로 내린다.
		"aicc.studio.reaper.enabled=false"
})
class StudioPromptTranslationTests {

	@Autowired
	private StudioGenerateService generateService;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private PromptTranslationPort translator;

	/** 큐 발행을 가로채 **실제로 실린 값**을 본다. */
	@MockitoBean
	private GpuJobPublisher publisher;

	private final java.util.List<Long> createdUsers = new java.util.ArrayList<>();

	@AfterEach
	void cleanUp() {
		if (createdUsers.isEmpty()) return;
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id IN (:ids)")
				.param("ids", createdUsers).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", createdUsers).update();
		createdUsers.clear();
	}

	@Test
	void sendsEnglishToTheQueueWhenThePromptIsKorean() {
		long userId = user();
		when(translator.toEnglish("딸기 먹는 귀여운 곰돌이"))
				.thenReturn(Optional.of("a cute bear eating strawberries"));

		generateService.generate(command(userId, "딸기 먹는 귀여운 곰돌이"));

		assertThat(published().prompt()).isEqualTo("a cute bear eating strawberries");
	}

	/**
	 * 영어로 쓴 사람은 그냥 보낸다.
	 *
	 * <p>LLM 은 몇 초가 걸린다. 옮길 것이 없는데 부르면 생성이 그만큼 느려지고 GPU 서버의
	 * ollama 도 헛돈다.
	 */
	@Test
	void doesNotCallTheTranslatorForAnEnglishPrompt() {
		long userId = user();

		generateService.generate(command(userId, "a watercolor cat, soft light"));

		assertThat(published().prompt()).isEqualTo("a watercolor cat, soft light");
		verify(translator, never()).toEnglish(any());
	}

	/** 섞어 쓴 것도 옮긴다. 한글이 하나라도 있으면 SDXL 이 못 읽는다. */
	@Test
	void translatesEvenWhenOnlyPartOfThePromptIsKorean() {
		long userId = user();
		when(translator.toEnglish("watercolor 로 그린 고양이"))
				.thenReturn(Optional.of("a cat painted in watercolor"));

		generateService.generate(command(userId, "watercolor 로 그린 고양이"));

		assertThat(published().prompt()).isEqualTo("a cat painted in watercolor");
	}

	/**
	 * 못 옮기면 <b>원문으로 보낸다.</b> 막지 않는다.
	 *
	 * <p>ollama 가 흔들릴 때 생성이 통째로 막히면 사용자는 아무것도 못 한다. 그림이 덜
	 * 맞는 편이 아무것도 안 나오는 것보다 낫다 — 대신 서버 로그에 남는다.
	 */
	@Test
	void fallsBackToTheOriginalWhenTranslationFails() {
		long userId = user();
		when(translator.toEnglish("비 온 뒤 골목길")).thenReturn(Optional.empty());

		generateService.generate(command(userId, "비 온 뒤 골목길"));

		assertThat(published().prompt()).isEqualTo("비 온 뒤 골목길");
	}

	/** 옮긴 값이 DB 에도 남는다. 그 문자열이 실제로 그림을 만든 것이라 기록도 그래야 한다. */
	@Test
	void storesTheTranslatedPromptOnTheJob() {
		long userId = user();
		when(translator.toEnglish("감자와 고구마")).thenReturn(Optional.of("potatoes and sweet potatoes"));

		generateService.generate(command(userId, "감자와 고구마"));

		String stored = jdbc.sql("SELECT prompt FROM studio_generate_jobs WHERE user_id = :u")
				.param("u", userId).query(String.class).single();
		assertThat(stored).isEqualTo("potatoes and sweet potatoes");
	}

	// ── 거들기 ────────────────────────────────────────────────

	private GpuJobPublisher.GenerateJobMessage published() {
		ArgumentCaptor<GpuJobPublisher.GenerateJobMessage> captor =
				ArgumentCaptor.forClass(GpuJobPublisher.GenerateJobMessage.class);
		verify(publisher).publishGenerate(captor.capture());
		return captor.getValue();
	}

	private static StudioGenerateCommand command(long userId, String prompt) {
		return new StudioGenerateCommand(userId, "sdxl-base", prompt, "", "1:1", 1024, null, null);
	}

	private long user() {
		long id = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "번역-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
		createdUsers.add(id);
		return id;
	}
}
