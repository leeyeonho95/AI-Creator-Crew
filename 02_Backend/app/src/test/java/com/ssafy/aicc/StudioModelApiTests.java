package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

/**
 * `GET /api/studio/models`(`docs/features/studio-image-generation.md` 1절 ④, 9절 2단계).
 *
 * <p>프론트 계약(`01_Frontend/src/shared/api/schema.ts` `StudioModelSchema`)이 바꿀 수 없는 기준이다.
 * 필드 이름이나 개수가 어긋나면 zod 파싱이 실패해 스튜디오 화면 전체가 뜨지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class StudioModelApiTests {

	/** V11 시드가 넣는 모델. 값은 AI 레지스트리(05_ML/generation/registry.py)에서 옮긴 것이다. */
	private static final String FAST = "sdxl-lightning-4";
	private static final String BASE = "sdxl-base";

	/** 프론트 `AspectSchema` 와 같은 값. V11 CHECK 의 허용 목록과도 같아야 한다. */
	private static final String[] ASPECTS = {"1:1", "4:5", "3:2", "16:9", "9:16"};

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;

	@AfterEach
	void restoreSeed() {
		/* 운영 레버(is_active)를 만지는 테스트가 있으므로 원래대로 돌린다.
		 *
		 * ⚠️ **조건 없이 전부 켜지 않는다.** 시드에는 <b>일부러 꺼 둔 모델</b>이 있다
		 *    (V56 의 {@code juggernaut-xl} — GPU 에 가중치가 있는지 확인될 때까지 비활성).
		 *    전부 켜면 복구가 아니라 없던 모델을 켜는 것이고, 그 모델의 sortOrder 15 가
		 *    FAST(10) 와 BASE(20) 사이로 끼어들어 뒤 시험이 보는 자리가 한 칸씩 밀린다.
		 *    그래서 시험 <b>두 개</b>가 깨졌다: 자리로 값을 보는 seedsTheSameValuesAsTheAiRegistry 와
		 *    앞 네 줄을 그대로 비교하는 ordersBySortOrderThenId 다 (2026-09-26).
		 *
		 *    이 시험들이 끄는 것은 FAST·BASE 뿐이다. 켜는 것도 그 둘로 한정한다. */
		jdbc.sql("UPDATE studio_models SET is_active = true WHERE id IN (:fast, :base)")
				.param("fast", FAST)
				.param("base", BASE)
				.update();
		jdbc.sql("DELETE FROM studio_models WHERE id LIKE 'test-%'").update();
		if (userId > 0) {
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
			userId = 0;
		}
	}

	/**
	 * 프론트 계약의 여덟 필드가 이름·타입 그대로 나온다.
	 *
	 * <p><b>개수는 세지 않는다.</b> 전에는 {@code hasSize(2)} 로 시드 개수를 박아 두어,
	 * 모델을 하나 더하는 것만으로 이 시험이 깨졌다(V28 의 {@code gms-image}).
	 * 여기서 보는 것은 <b>한 줄의 모양</b>이지 목록의 길이가 아니다.
	 */
	@Test
	void servesTheFieldsTheFrontendContractExpects() throws Exception {
		mockMvc.perform(get("/api/studio/models").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(greaterThanOrEqualTo(2))))
				.andExpect(jsonPath("$.data[0].canEdit").isBoolean())
				.andExpect(jsonPath("$.data[0].id").isString())
				.andExpect(jsonPath("$.data[0].name").isString())
				.andExpect(jsonPath("$.data[0].priceToken").isNumber())
				.andExpect(jsonPath("$.data[0].sortOrder").isNumber())
				.andExpect(jsonPath("$.data[0].isActive").value(true))
				.andExpect(jsonPath("$.data[0].aspects").isArray())
				.andExpect(jsonPath("$.data[0].resolutions").isArray())
				// 엔진 세부는 나가지 않는다. 체크포인트 경로·스텝 범위는 AI 서버가 들고 있다.
				.andExpect(jsonPath("$.data[0].repo").doesNotExist())
				.andExpect(jsonPath("$.data[0].loader").doesNotExist())
				.andExpect(jsonPath("$.data[0].steps").doesNotExist())
				.andExpect(jsonPath("$.data[0].cfgScale").doesNotExist())
				.andExpect(jsonPath("$.data[0].description").doesNotExist());
	}

	/** 응답 객체에 계약 밖의 키가 섞이지 않는다. */
	@Test
	void exposesExactlyTheContractKeys() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/studio/models").with(authentication(actor())))
				.andExpect(status().isOk())
				.andReturn();
		// keys() 는 Set 을 돌려준다. List 로 캐스팅하면 ClassCastException 이다.
		java.util.Collection<String> keys =
				JsonPath.read(result.getResponse().getContentAsString(), "$.data[0].keys()");

		assertThat(keys).containsExactlyInAnyOrder(
				"id", "name", "priceToken", "sortOrder", "isActive", "aspects", "resolutions",
				// V28. 없으면 화면이 모든 모델을 「못 고친다」로 읽어 AI 가이드가 모델을 못 바꾼다
				"canEdit");
	}

	/** 시드 값이 AI 레지스트리와 같다. 한쪽만 고치면 화면 단가와 실제 과금이 어긋난다. */
	@Test
	void seedsTheSameValuesAsTheAiRegistry() throws Exception {
		mockMvc.perform(get("/api/studio/models").with(authentication(actor())))
				.andExpect(status().isOk())
				// sortOrder 오름차순이라 빠른 생성(10)이 먼저다.
				.andExpect(jsonPath("$.data[0].id").value(FAST))
				.andExpect(jsonPath("$.data[0].name").value("빠른 생성 (4스텝)"))
				.andExpect(jsonPath("$.data[0].priceToken").value(10))
				.andExpect(jsonPath("$.data[0].sortOrder").value(10))
				.andExpect(jsonPath("$.data[1].id").value(BASE))
				.andExpect(jsonPath("$.data[1].name").value("SDXL 1.0"))
				.andExpect(jsonPath("$.data[1].priceToken").value(30))
				.andExpect(jsonPath("$.data[1].sortOrder").value(20))
				// 배열도 두 모델 모두 본다. 한쪽만 보면 나머지 모델의 규격이 조용히 바뀐다.
				.andExpect(jsonPath("$.data[0].resolutions", contains(1024, 1536)))
				.andExpect(jsonPath("$.data[1].resolutions", contains(1024, 1536)))
				.andExpect(jsonPath("$.data[0].aspects", containsInAnyOrder(ASPECTS)))
				.andExpect(jsonPath("$.data[1].aspects", containsInAnyOrder(ASPECTS)));
	}

	/**
	 * 비율 다섯 가지가 프론트 `AspectSchema` 와 같은 값이다.
	 *
	 * <p>`everyItem(in(...)) + hasSize(5)` 로는 부족하다. 그 조합은 포함 관계만 보므로
	 * `['1:1','1:1','1:1','1:1','1:1']` 도 통과하고, V11 CHECK 는 중복 원소를 막지 않아
	 * 실제로 들어갈 수 있는 값이다. 다섯 종이 다 있는지는 containsInAnyOrder 로만 확인된다.
	 */
	@Test
	void offersEveryAspectTheFrontendKnows() throws Exception {
		mockMvc.perform(get("/api/studio/models").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].aspects", containsInAnyOrder(ASPECTS)))
				.andExpect(jsonPath("$.data[1].aspects", containsInAnyOrder(ASPECTS)));
	}

	/** 2048 은 AI 서버가 아직 열지 않았다. 시드에서 빼 두면 프론트 수정 없이 선택지에서 사라진다. */
	@Test
	void doesNotOfferTheResolutionTheAiServerHasNotOpened() throws Exception {
		mockMvc.perform(get("/api/studio/models").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].resolutions", contains(1024, 1536)))
				// hasItem 이어야 한다. contains 는 순서·개수 완전일치라
				// not(contains(2048)) 은 평탄화된 네 원소와 크기가 달라 늘 통과한다.
				.andExpect(jsonPath("$.data[*].resolutions[*]", not(hasItem(2048))));
	}

	/** `is_active` 는 운영 레버다. 끄면 목록에서 사라진다. */
	@Test
	void hidesModelsTurnedOff() throws Exception {
		jdbc.sql("UPDATE studio_models SET is_active = false WHERE id = :id").param("id", BASE).update();

		/* **사라졌는지를 본다.** 개수로 재면 모델을 더할 때마다 깨진다 —
		   이 시험의 주장은 「끈 모델이 목록에 없다」이지 「목록이 한 줄이다」가 아니다 */
		mockMvc.perform(get("/api/studio/models").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[*].id", hasItem(FAST)))
				.andExpect(jsonPath("$.data[*].id", not(hasItem(BASE))));
	}

	/** 정렬은 `sortOrder` → `id` 다. 같은 순서값이면 순서가 흔들리지 않게 id 가 가른다. */
	@Test
	void ordersBySortOrderThenId() throws Exception {
		insertModel("test-b", 10);
		insertModel("test-a", 10);

		MvcResult result = mockMvc.perform(get("/api/studio/models").with(authentication(actor())))
				.andExpect(status().isOk())
				.andReturn();
		List<String> ids = JsonPath.read(result.getResponse().getContentAsString(), "$.data[*].id");

		// sortOrder 10 묶음 안에서 id 오름차순이고, sortOrder 20 인 SDXL 1.0 이 마지막이다.
		// 상대 순서만 비교하면 ORDER BY 에서 id 를 떼도 통과할 수 있다 — 동순위 네 행을
		// 플래너가 (is_active, sort_order, id) 인덱스로 훑으면 id 순으로 나오기 때문이다.
		/* sortOrder 25 인 gms-image 가 뒤에 붙는다(V28). 앞쪽 상대 순서가 이 시험의 주장이다.
		   V56 의 juggernaut-xl 은 sortOrder 15 라 켜져 있으면 test-b 와 BASE 사이에 끼지만,
		   시드가 비활성이라 목록에 없다 — 활성 모델을 sortOrder 10~20 사이에 더하면 여기가 깨진다 */
		assertThat(ids).startsWith(FAST, "test-a", "test-b", BASE);
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/studio/models"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	/** 프론트가 모르는 비율·해상도는 DB가 막는다. 들어가면 화면 전체가 파싱 실패로 죽는다. */
	@Test
	void rejectsValuesTheFrontendCannotParse() {
		assertThat(insertFails("test-aspect", "ARRAY['2:3']::text[]", "ARRAY[1024]::integer[]")).isTrue();
		assertThat(insertFails("test-res", "ARRAY['1:1']::text[]", "ARRAY[512]::integer[]")).isTrue();
		assertThat(insertFails("test-empty", "ARRAY[]::text[]", "ARRAY[1024]::integer[]")).isTrue();
	}

	/**
	 * CHECK 위반으로만 막혔다고 센다. RuntimeException 을 통째로 받으면 SQL 오타나 칼럼 개명,
	 * PK 중복까지 "막혔다"가 되어 세 케이스가 형식적으로만 초록불이 된다.
	 */
	private boolean insertFails(String id, String aspects, String resolutions) {
		try {
			jdbc.sql("""
					INSERT INTO studio_models (id, display_name, price_token, sort_order, aspects, resolutions)
					VALUES (:id, 'test', 1, 99, %s, %s)
					""".formatted(aspects, resolutions))
					.param("id", id)
					.update();
			return false;
		} catch (DataIntegrityViolationException expected) {
			return expected.getMessage() != null
					&& expected.getMessage().contains("ck_studio_models_");
		}
	}

	private void insertModel(String id, int sortOrder) {
		jdbc.sql("""
				INSERT INTO studio_models (id, display_name, price_token, sort_order, aspects, resolutions)
				VALUES (:id, :id, 1, :sortOrder, ARRAY['1:1']::text[], ARRAY[1024]::integer[])
				""")
				.param("id", id)
				.param("sortOrder", sortOrder)
				.update();
	}

	private UsernamePasswordAuthenticationToken actor() {
		if (userId == 0) {
			userId = jdbc.sql("INSERT INTO users (nickname) VALUES ('studio-u') RETURNING id")
					.query(Long.class).single();
		}
		long id = userId;
		AuthenticatedPrincipal principal = () -> id;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
