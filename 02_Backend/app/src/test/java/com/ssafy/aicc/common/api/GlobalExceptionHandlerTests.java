package com.ssafy.aicc.common.api;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.error.ErrorDetails;
import com.ssafy.aicc.common.error.GlobalExceptionHandler;
import com.ssafy.aicc.common.trace.TraceIdFilter;

class GlobalExceptionHandlerTests {

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
				.setControllerAdvice(new GlobalExceptionHandler())
				.addFilters(new TraceIdFilter())
				.build();
	}

	@Test
	void wrapsSuccessfulResponseInData() throws Exception {
		mockMvc.perform(get("/test/success"))
				.andExpect(status().isOk())
				.andExpect(header().exists(TraceIdFilter.TRACE_ID_HEADER))
				.andExpect(jsonPath("$.data.value").value("ok"));
	}

	@Test
	void serializesCursorPageWithTotal() throws Exception {
		mockMvc.perform(get("/test/cursor-with-total"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].value").value("first"))
				.andExpect(jsonPath("$.data.nextCursor").value("next-page"))
				.andExpect(jsonPath("$.data.hasNext").value(true))
				.andExpect(jsonPath("$.data.total").value(10));
	}

	@Test
	void omitsTotalWhenCursorPageDoesNotNeedIt() throws Exception {
		mockMvc.perform(get("/test/cursor-without-total"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.nextCursor").value(nullValue()))
				.andExpect(jsonPath("$.data.hasNext").value(false))
				.andExpect(jsonPath("$.data.total").doesNotExist());
	}

	@Test
	void mapsBusinessExceptionToItsErrorCode() throws Exception {
		String traceId = "frontend-request-123";

		mockMvc.perform(get("/test/not-found")
					.header(TraceIdFilter.TRACE_ID_HEADER, traceId))
				.andExpect(status().isNotFound())
				.andExpect(header().string(TraceIdFilter.TRACE_ID_HEADER, traceId))
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
				.andExpect(jsonPath("$.message").value("요청한 리소스를 찾을 수 없습니다."))
				.andExpect(jsonPath("$.traceId").value(traceId))
				.andExpect(jsonPath("$.fields").isArray())
				.andExpect(jsonPath("$.details").value(nullValue()))
				.andExpect(jsonPath("$.error").doesNotExist());
	}

	@Test
	void mapsStructuredBusinessErrorDetails() throws Exception {
		mockMvc.perform(get("/test/conflict"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CONFLICT"))
				.andExpect(jsonPath("$.fields").isEmpty())
				.andExpect(jsonPath("$.details.required").value("120"))
				.andExpect(jsonPath("$.details.balance").value("40"));
	}

	@Test
	void mapsRequestBodyValidationErrorsToFields() throws Exception {
		mockMvc.perform(post("/test/validation")
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"nickname":""}
							"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.fields[0].field").value("nickname"))
				.andExpect(jsonPath("$.fields[0].reason").value("공백일 수 없습니다."))
				.andExpect(jsonPath("$.details").value(nullValue()));
	}

	@Test
	void mapsMalformedJsonWithoutExposingParserDetails() throws Exception {
		mockMvc.perform(post("/test/validation")
					.contentType(MediaType.APPLICATION_JSON)
					.content("{invalid"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
				.andExpect(jsonPath("$.message").value("요청 형식이 올바르지 않습니다."))
				.andExpect(jsonPath("$.fields").isEmpty())
				.andExpect(jsonPath("$.details").value(nullValue()));
	}

	@RestController
	@RequestMapping("/test")
	private static class TestController {

		@GetMapping("/success")
		ApiResponse<TestResponse> success() {
			return ApiResponse.of(new TestResponse("ok"));
		}

		@GetMapping("/not-found")
		ApiResponse<Void> notFound() {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
		}

		@GetMapping("/cursor-with-total")
		ApiResponse<CursorPageResponse<TestResponse>> cursorWithTotal() {
			return ApiResponse.of(CursorPageResponse.withTotal(
					List.of(new TestResponse("first")),
					"next-page",
					true,
					10
			));
		}

		@GetMapping("/cursor-without-total")
		ApiResponse<CursorPageResponse<TestResponse>> cursorWithoutTotal() {
			return ApiResponse.of(CursorPageResponse.of(List.of(), null, false));
		}

		@GetMapping("/conflict")
		ApiResponse<Void> conflict() {
			throw new BusinessException(
					CommonErrorCode.CONFLICT,
					new BalanceDetails("120", "40")
			);
		}

		@PostMapping("/validation")
		ApiResponse<TestResponse> validate(@Valid @RequestBody TestRequest request) {
			return ApiResponse.of(new TestResponse(request.nickname()));
		}
	}

	private record TestRequest(@NotBlank(message = "공백일 수 없습니다.") String nickname) {
	}

	private record TestResponse(String value) {
	}

	private record BalanceDetails(String required, String balance) implements ErrorDetails {
	}
}
