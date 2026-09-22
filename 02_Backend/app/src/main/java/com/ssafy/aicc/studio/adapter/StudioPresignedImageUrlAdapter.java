package com.ssafy.aicc.studio.adapter;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.studio.application.GeneratedImageUrlPort;

/**
 * 생성 결과의 열람 주소. 갤러리(`aicc.storage.get-url-ttl`, 기본 10분)와 <b>TTL을 분리한다.</b>
 *
 * <p>프론트는 `done` 결과를 컴포넌트 상태에 들고 있고 갱신 경로가 없다. 10분을 쓰면
 * 화면에 떠 있던 그림이 10분 뒤 403으로 깨진다(설계 문서 4절 ⚠️).
 *
 * <p>presign 자체는 artwork 모듈의 해석기에 위임한다. app 모듈에는 S3 SDK가 없고,
 * 같은 버킷·같은 서명 방식을 두 곳에서 짤 이유가 없다.
 */
@Component
class StudioPresignedImageUrlAdapter implements GeneratedImageUrlPort {

	private final ArtworkImageUrlResolver resolver;
	private final Duration ttl;

	StudioPresignedImageUrlAdapter(
			ArtworkImageUrlResolver resolver,
			@Value("${aicc.storage.studio-presign-ttl:60m}") Duration ttl
	) {
		this.resolver = resolver;
		this.ttl = ttl;
	}

	@Override
	public String mediumUrl(String objectKey) {
		return resolver.resolve(objectKey, ttl);
	}
}
