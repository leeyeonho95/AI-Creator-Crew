package com.ssafy.aicc.studio.adapter;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.generated.GeneratedArtworkRegistration;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkRegistration.Command;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkRegistration.Registered;
import com.ssafy.aicc.artwork.generated.GeneratedImageUnavailableException;
import com.ssafy.aicc.studio.application.GeneratedArtworkPort;
import com.ssafy.aicc.studio.application.GeneratedObjectMissingException;

/**
 * 생성물 등록은 Artwork 소유 쓰기다({@link GeneratedArtworkRegistration}, MSA 3a). 전환기에는 같은 프로세스라
 * 직접 부른다. Studio 를 떼어내는 5단계에서 {@code POST /internal/v1/artworks/generated} 원격 호출로 바꾼다 —
 * 이 어댑터만 바뀌고 Studio 쪽 포트는 그대로다.
 */
@Component
class StudioGeneratedArtworkAdapter implements GeneratedArtworkPort {

	private final GeneratedArtworkRegistration registration;

	StudioGeneratedArtworkAdapter(GeneratedArtworkRegistration registration) {
		this.registration = registration;
	}

	@Override
	public StoredArtwork store(StoreGeneratedArtwork command) {
		try {
			Registered registered = registration.register(new Command(
					command.creatorId(), command.objectKey(), command.title(), command.prompt(),
					command.modelName(), command.seed(), command.width(), command.height()));
			return new StoredArtwork(registered.artworkId(), registered.reused());
		} catch (GeneratedImageUnavailableException exception) {
			throw new GeneratedObjectMissingException(exception.objectKey(), exception.getCause());
		}
	}
}
