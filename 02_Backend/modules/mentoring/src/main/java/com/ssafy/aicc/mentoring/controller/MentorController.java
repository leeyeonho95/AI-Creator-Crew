package com.ssafy.aicc.mentoring.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.mentoring.dto.MentorListResponse;
import com.ssafy.aicc.mentoring.dto.MentorProfileResponse;
import com.ssafy.aicc.mentoring.service.MentorDirectoryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 멘토 찾기·프로필(SC-18 · SC-19).
 *
 * <p><b>로그인이 필요하다.</b> 추천이 「내 투표 기록」에서 나오므로 보는 사람이 누구인지
 * 몰라도 되는 화면이 아니다. 목록 자체는 공개해도 되지만 그러면 추천 칸이 늘 비고,
 * 화면은 그 칸을 전제로 짜여 있다.
 */
@Tag(name = "Mentoring", description = "멘토 찾기 API")
@RestController
@RequestMapping("/api/mentors")
public class MentorController {

	private final MentorDirectoryService directoryService;

	public MentorController(MentorDirectoryService directoryService) {
		this.directoryService = directoryService;
	}

	/**
	 * @param style 화풍으로 거른다. 그 화풍에 <b>자격이 있는</b> 멘토만 남는다
	 * @param sort  {@code rating} 성적순 · {@code response} 잘 답하는 순
	 */
	@Operation(summary = "멘토 찾기")
	@GetMapping
	public ApiResponse<MentorListResponse> list(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@RequestParam(name = "style", required = false) Long style,
			@RequestParam(name = "sort", required = false) String sort
	) {
		return ApiResponse.of(directoryService.list(principal.userId(), style, sort));
	}

	@Operation(summary = "멘토 프로필")
	@GetMapping("/{userId}")
	public ApiResponse<MentorProfileResponse> profile(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("userId") String userId
	) {
		return ApiResponse.of(directoryService.profile(principal.userId(), parse(userId)));
	}

	/** 숫자가 아니면 404 다. 400 을 주면 「번호 형식은 맞다」가 새어 나간다. */
	private static long parse(String value) {
		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "멘토를 찾을 수 없습니다.");
		}
	}
}
