package com.ssafy.aicc.artwork.service;

import java.time.Duration;

public interface ArtworkImageUrlResolver {

	String resolve(String objectKey);

	/**
	 * 수명을 지정해 만든다. 화면이 결과를 들고 있는 시간이 갤러리와 다른 경우에 쓴다 —
	 * 스튜디오는 `done` 응답을 컴포넌트 상태에 두고 갱신하지 않으므로 기본 10분이면
	 * 떠 있던 그림이 10분 뒤 403으로 깨진다.
	 *
	 * <p>AWS SDK 타입을 밖으로 내보내지 않으려고 여기에 둔다. app 모듈에는 S3 SDK가 없다.
	 */
	String resolve(String objectKey, Duration ttl);

	String resolveDownload(String objectKey, String originalFilename, String contentType);
}
