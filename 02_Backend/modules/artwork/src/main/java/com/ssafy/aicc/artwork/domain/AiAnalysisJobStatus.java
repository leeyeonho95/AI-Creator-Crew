package com.ssafy.aicc.artwork.domain;

public enum AiAnalysisJobStatus {
	QUEUED,
	RUNNING,
	RETRY_WAIT,
	SUCCEEDED,
	FAILED
}
