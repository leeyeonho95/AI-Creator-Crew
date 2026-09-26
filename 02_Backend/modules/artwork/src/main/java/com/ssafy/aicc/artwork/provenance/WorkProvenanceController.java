package com.ssafy.aicc.artwork.provenance;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;

@RestController
@RequestMapping("/api/works")
public class WorkProvenanceController {

	private final WorkProvenanceService provenance;

	public WorkProvenanceController(WorkProvenanceService provenance) {
		this.provenance = provenance;
	}

	@GetMapping("/{workId}/provenance")
	public ApiResponse<WorkProvenanceResponse> get(@PathVariable("workId") long artworkId) {
		return ApiResponse.of(provenance.get(artworkId));
	}
}
