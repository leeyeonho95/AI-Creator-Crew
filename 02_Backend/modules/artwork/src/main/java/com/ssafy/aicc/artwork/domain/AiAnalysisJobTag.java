package com.ssafy.aicc.artwork.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

@Entity
@Table(name = "ai_analysis_job_tags", schema = "artwork")
public class AiAnalysisJobTag {

	@EmbeddedId
	private AiAnalysisJobTagId id;

	@MapsId("analysisJobId")
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "analysis_job_id", nullable = false)
	private AiAnalysisJob analysisJob;

	@MapsId("tagId")
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "tag_id", nullable = false)
	private Tag tag;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private TagCategory axis;

	@Column(name = "parent_tag_id")
	private Long parentTagId;

	@Column(nullable = false, precision = 5, scale = 4)
	private BigDecimal confidence;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	protected AiAnalysisJobTag() {
	}

	public static AiAnalysisJobTag record(AiAnalysisJob job, Tag tag, TagCategory axis,
			Long parentTagId, BigDecimal confidence) {
		AiAnalysisJobTag result = new AiAnalysisJobTag();
		result.id = new AiAnalysisJobTagId(job.getId(), tag.getId());
		result.analysisJob = job;
		result.tag = tag;
		result.axis = axis;
		result.parentTagId = parentTagId;
		result.confidence = confidence;
		return result;
	}

	/**
	 * 등록 화면이 「이 화풍을 얼마나 확신하나」를 보여주는 데 쓴다.
	 * 확신도는 여기에만 있다 — `artwork_tags` 에는 안 적는다(사람이 고친 태그와 섞여서).
	 */
	public Tag getTag() {
		return tag;
	}

	public BigDecimal getConfidence() {
		return confidence;
	}

	public TagCategory getAxis() {
		return axis;
	}

}
