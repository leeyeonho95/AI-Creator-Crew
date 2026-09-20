package com.ssafy.aicc.artwork.web;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.service.AiVocabularySyncResult;
import com.ssafy.aicc.artwork.service.AiVocabularySyncService;

@RestController
@RequestMapping("/api/admin/ai/vocabulary")
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
public class AiVocabularyAdminController {

	private final AiVocabularySyncService syncService;

	public AiVocabularyAdminController(AiVocabularySyncService syncService) {
		this.syncService = syncService;
	}

	@PostMapping("/sync")
	public ResponseEntity<AiVocabularySyncResult> synchronize() {
		return ResponseEntity.ok(syncService.synchronize());
	}
}
