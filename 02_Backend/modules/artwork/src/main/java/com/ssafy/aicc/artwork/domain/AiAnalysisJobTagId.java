package com.ssafy.aicc.artwork.domain;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class AiAnalysisJobTagId implements Serializable {

	@Column(name = "analysis_job_id")
	private Long analysisJobId;

	@Column(name = "tag_id")
	private Long tagId;

	protected AiAnalysisJobTagId() {
	}

	public AiAnalysisJobTagId(Long analysisJobId, Long tagId) {
		this.analysisJobId = analysisJobId;
		this.tagId = tagId;
	}

	@Override
	public boolean equals(Object other) {
		if (this == other) {
			return true;
		}
		if (!(other instanceof AiAnalysisJobTagId that)) {
			return false;
		}
		return Objects.equals(analysisJobId, that.analysisJobId) && Objects.equals(tagId, that.tagId);
	}

	@Override
	public int hashCode() {
		return Objects.hash(analysisJobId, tagId);
	}
}
