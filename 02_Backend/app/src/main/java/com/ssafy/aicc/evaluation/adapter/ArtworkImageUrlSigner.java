package com.ssafy.aicc.evaluation.adapter;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.evaluation.application.ImageUrlSigner;

/** {@link ImageUrlSigner} 의 같은 프로세스 구현 — Artwork 의 서명 발급기를 그대로 쓴다(MSA 4단계) */
@Component
class ArtworkImageUrlSigner implements ImageUrlSigner {

	private final ArtworkImageUrlResolver resolver;

	ArtworkImageUrlSigner(ArtworkImageUrlResolver resolver) {
		this.resolver = resolver;
	}

	@Override
	public String resolve(String objectKey) {
		return resolver.resolve(objectKey);
	}
}
