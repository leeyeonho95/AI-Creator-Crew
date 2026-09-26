package com.ssafy.aicc.studio.adapter;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.generated.GeneratedArtworkStates;
import com.ssafy.aicc.studio.application.GeneratedArtworkStatePort;

/**
 * 같은 프로세스의 app 에서 생성물 작품 상태를 Artwork 서비스로 읽는다(MSA 5단계). studio-service 는 같은 값을
 * 내부 API 로 받는다({@code RemoteGeneratedArtworkStates}).
 */
@Component
class LocalGeneratedArtworkStates implements GeneratedArtworkStatePort {

	private final GeneratedArtworkStates states;

	LocalGeneratedArtworkStates(GeneratedArtworkStates states) {
		this.states = states;
	}

	@Override
	public Map<Long, ArtworkState> find(Collection<Long> artworkIds) {
		Map<Long, ArtworkState> found = new LinkedHashMap<>();
		states.find(artworkIds).forEach((id, state) -> found.put(id, new ArtworkState(state.status(), state.hidden())));
		return found;
	}
}
