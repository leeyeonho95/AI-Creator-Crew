package com.ssafy.aicc.config;

import java.nio.charset.StandardCharsets;

import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@RestController
class LocalTestUiAssetController {

	@GetMapping(value = "/dev/assets/test-ui.css", produces = "text/css")
	ResponseEntity<Resource> testUiCss() {
		return ResponseEntity.ok()
				.contentType(new MediaType("text", "css", StandardCharsets.UTF_8))
				.cacheControl(CacheControl.noStore())
				.body(new ClassPathResource("dev-test/test-ui.css"));
	}
}
