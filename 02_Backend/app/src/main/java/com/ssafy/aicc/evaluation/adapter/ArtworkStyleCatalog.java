package com.ssafy.aicc.evaluation.adapter;

import java.util.List;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.service.StyleDirectory;
import com.ssafy.aicc.evaluation.application.StyleCatalog;

/**
 * {@link StyleCatalog} 의 같은 프로세스 구현. 화풍 목록은 Artwork 소유라 {@code tags} 를 읽지 않고 Artwork 의
 * {@link StyleDirectory} 를 부른다(MSA 4단계). evaluation-service 는 같은 목록을 Artwork 내부 API 로 받는다.
 */
@Component

class ArtworkStyleCatalog implements StyleCatalog {

	private final StyleDirectory styles;

	ArtworkStyleCatalog(StyleDirectory styles) {
		this.styles = styles;
	}

	@Override
	public List<Style> activeStyles() {
		return styles.activeStyles().stream()
				.map(style -> new Style(style.id(), style.code(), style.displayName()))
				.toList();
	}

	@Override
	public boolean isActiveStyle(long styleTagId) {
		return styles.activeStyles().stream().anyMatch(style -> style.id() == styleTagId);
	}
}
