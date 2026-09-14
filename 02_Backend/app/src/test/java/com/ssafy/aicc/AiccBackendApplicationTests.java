package com.ssafy.aicc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AiccBackendApplicationTests {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void contextLoads() {
	}

	@Test
	void exposesExternalOpenApiDocument() throws Exception {
		mockMvc.perform(get("/v3/api-docs/external-api"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.openapi").isNotEmpty())
				.andExpect(jsonPath("$.info.title").value("AICC API"))
				.andExpect(jsonPath("$.info.version").value("1.0.0"))
				.andExpect(jsonPath("$.paths['/api/system/status'].get").exists())
				.andExpect(jsonPath("$.paths['/api/users/me'].get").exists());
	}

	@Test
	void readsSystemStatusThroughDatabase() throws Exception {
		mockMvc.perform(get("/api/system/status"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("UP"));
	}

	@Test
	void exposesInternalOpenApiDocument() throws Exception {
		mockMvc.perform(get("/v3/api-docs/internal-api"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.info.title").value("AICC API"));
	}

	@Test
	void redirectsSwaggerUiEntryPoint() throws Exception {
		mockMvc.perform(get("/swagger-ui.html"))
				.andExpect(status().is3xxRedirection())
				.andExpect(header().string(HttpHeaders.LOCATION, "/swagger-ui/index.html"));
	}

	@Test
	void preservesForwardedPrefixInSwaggerUiRedirect() throws Exception {
		mockMvc.perform(get("/swagger-ui.html")
					.header("X-Forwarded-Prefix", "/dev"))
				.andExpect(status().is3xxRedirection())
				.andExpect(header().string(HttpHeaders.LOCATION, "/dev/swagger-ui/index.html"));
	}

}
