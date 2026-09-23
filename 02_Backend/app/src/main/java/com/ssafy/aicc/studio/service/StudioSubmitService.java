package com.ssafy.aicc.studio.service;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.generated.GeneratedArtworkSubmission;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkSubmission.Command;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkSubmission.Submitted;
import com.ssafy.aicc.studio.application.GeneratedImageUrlPort;
import com.ssafy.aicc.studio.dto.StudioSubmitRequest;
import com.ssafy.aicc.studio.dto.StudioSubmitResponse;

/**
 * 스튜디오에서 만든 그림을 출품한다(`docs/스튜디오_출품_계획.md`).
 *
 * <p><b>이게 없어서 생긴 일.</b> 확인 화면의 등록 버튼이
 * {@code POST /api/studio/works/{id}/submit} 을 부르는데 서버에 없어서 404 였다.
 * 그림은 만들어졌고 태그도 붙었는데 <b>출품만 안 됐다.</b>
 *
 * <p>작품·태그·메타데이터를 바꾸는 일은 Artwork 소유라 {@link GeneratedArtworkSubmission} 이 한다(MSA 3c).
 * 여기는 스튜디오 화면이 쓰는 응답(중간 크기 서명 URL)만 만든다.
 */
@Service
public class StudioSubmitService {

	private final GeneratedArtworkSubmission submission;
	private final GeneratedImageUrlPort imageUrls;

	public StudioSubmitService(GeneratedArtworkSubmission submission, GeneratedImageUrlPort imageUrls) {
		this.submission = submission;
		this.imageUrls = imageUrls;
	}

	public StudioSubmitResponse submit(long userId, long workId, StudioSubmitRequest request) {
		Submitted submitted = submission.submit(userId, workId, new Command(
				request.title(), request.styleId(), request.description(), request.tags(), request.prompt(),
				request.model(), request.promptVisibility(), request.promptPrice()));
		return new StudioSubmitResponse(
				String.valueOf(submitted.artworkId()),
				imageUrls.mediumUrl(submitted.imageObjectKey()),
				submitted.width(),
				submitted.height());
	}
}
