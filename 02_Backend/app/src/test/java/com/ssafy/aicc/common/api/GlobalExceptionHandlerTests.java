package com.ssafy.aicc.common.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.ssafy.aicc.common.error.GlobalExceptionHandler;

class GlobalExceptionHandlerTests {

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();
	}

	@Test
	void wrapsSuccessfulResponseInData() throws Exception {
		mockMvc.perform(get("/test/success"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.value").value("ok"));
	}

	@Test
	void mapsBusinessExceptionToItsErrorCode() throws Exception {
		mockMvc.perform(get("/test/not-found"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
				.andExpect(jsonPath("$.message").value("요청한 리소스를 찾을 수 없습니다."))
				.andExpect(jsonPath("$.traceId").isNotEmpty())
				.andExpect(jsonPath("$.fields").isArray())
				.andExpect(jsonPath("$.error").doesNotExist());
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
				.andExpect(jsonPath("$.fields[0].reason").value("공백일 수 없습니다."));
	}

	@Test
	void mapsMalformedJsonWithoutExposingParserDetails() throws Exception {
		mockMvc.perform(post("/test/validation")
					.contentType(MediaType.APPLICATION_JSON)
					.content("{invalid"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
				.andExpect(jsonPath("$.message").value("요청 형식이 올바르지 않습니다."))
				.andExpect(jsonPath("$.fields").isEmpty());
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

		@PostMapping("/validation")
		ApiResponse<TestResponse> validate(@Valid @RequestBody TestRequest request) {
			return ApiResponse.of(new TestResponse(request.nickname()));
		}
	}

	private record TestRequest(@NotBlank(message = "공백일 수 없습니다.") String nickname) {
	}

	private record TestResponse(String value) {
	}
}
