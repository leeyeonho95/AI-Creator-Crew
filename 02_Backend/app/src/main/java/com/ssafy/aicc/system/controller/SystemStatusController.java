package com.ssafy.aicc.system.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.system.dto.SystemStatusResponse;
import com.ssafy.aicc.system.service.SystemStatusService;

@Tag(name = "System", description = "Application integration status")
@RestController
@RequestMapping("/api/system")
public class SystemStatusController {

	private final SystemStatusService systemStatusService;

	public SystemStatusController(SystemStatusService systemStatusService) {
		this.systemStatusService = systemStatusService;
	}

	@Operation(summary = "Check application and database integration")
	@GetMapping("/status")
	public ApiResponse<SystemStatusResponse> getStatus() {
		return ApiResponse.of(systemStatusService.getStatus());
	}
}
