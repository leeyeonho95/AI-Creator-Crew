package com.ssafy.aicc.system.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.system.dto.SystemStatusResponse;
import com.ssafy.aicc.system.repository.DatabaseProbeRepository;

@Service
public class SystemStatusService {

	private final DatabaseProbeRepository databaseProbeRepository;

	public SystemStatusService(DatabaseProbeRepository databaseProbeRepository) {
		this.databaseProbeRepository = databaseProbeRepository;
	}

	@Transactional(readOnly = true)
	public SystemStatusResponse getStatus() {
		databaseProbeRepository.verifyConnection();
		return new SystemStatusResponse("UP");
	}
}
