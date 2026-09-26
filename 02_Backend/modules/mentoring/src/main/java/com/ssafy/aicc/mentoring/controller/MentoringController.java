package com.ssafy.aicc.mentoring.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.mentoring.domain.MentoringThread;
import com.ssafy.aicc.mentoring.dto.AnswerRequest;
import com.ssafy.aicc.mentoring.dto.ArchiveRequest;
import com.ssafy.aicc.mentoring.dto.MentorAskRequest;
import com.ssafy.aicc.mentoring.dto.MentorAskResponse;
import com.ssafy.aicc.mentoring.dto.MentorInboxResponse;
import com.ssafy.aicc.mentoring.dto.MentoringThreadResponse;
import com.ssafy.aicc.mentoring.dto.MyMentoringsResponse;
import com.ssafy.aicc.mentoring.dto.RateRequest;
import com.ssafy.aicc.mentoring.dto.RespondRequest;
import com.ssafy.aicc.mentoring.service.MentoringAskService;
import com.ssafy.aicc.mentoring.service.MentoringThreadService;
import com.ssafy.aicc.mentoring.service.MentoringViewService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 멘토링 요청과 대화(SC-20 ~ SC-22).
 *
 * <p><b>쓰기는 전부 스레드 전체를 돌려준다.</b> 화면이 응답으로 캐시를 덮어쓰기 때문이다
 * (`useThreadMutation`) — 일부만 주면 나머지 칸이 사라진다.
 */
@Tag(name = "Mentoring", description = "멘토링 API")
@RestController
@RequestMapping("/api/mentorings")
public class MentoringController {

	private final MentoringAskService askService;
	private final MentoringThreadService threadService;
	private final MentoringViewService viewService;

	public MentoringController(
			MentoringAskService askService,
			MentoringThreadService threadService,
			MentoringViewService viewService
	) {
		this.askService = askService;
		this.threadService = threadService;
		this.viewService = viewService;
	}

	/**
	 * 요청 보내기(SC-20). <b>예치 영수증이 있어야 한다.</b>
	 *
	 * <p>예치는 멘티가 직접 서명한다 — 컨트랙트가 호출자의 토큰을 끌어가므로 릴레이어가
	 * 대신 못 한다. 화면이 {@code approve} → {@code request} 두 번 서명하고 그 해시를 보낸다.
	 */
	@Operation(summary = "멘토링 요청")
	@PostMapping
	public ApiResponse<MentorAskResponse> ask(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@Valid @RequestBody MentorAskRequest request
	) {
		MentoringThread thread = askService.ask(
				principal.userId(),
				parse(request.mentorId(), "멘토를 찾을 수 없습니다."),
				request.workId() == null || request.workId().isBlank()
						? null : parse(request.workId(), "작품을 찾을 수 없습니다."),
				request.question(),
				request.txHash());
		// 잔액은 체인을 한 번 더 읽어야 해서 화면이 따로 부른다. 여기서는 예치 금액만 확정한다
		return ApiResponse.of(MentorAskResponse.from(thread, null));
	}

	@Operation(summary = "내가 보낸 요청")
	@GetMapping("/mine")
	public ApiResponse<MyMentoringsResponse> mine(
			@AuthenticationPrincipal AuthenticatedPrincipal principal) {
		return ApiResponse.of(viewService.mine(principal.userId()));
	}

	@Operation(summary = "받은 요청함")
	@GetMapping("/inbox")
	public ApiResponse<MentorInboxResponse> inbox(
			@AuthenticationPrincipal AuthenticatedPrincipal principal) {
		return ApiResponse.of(viewService.inbox(principal.userId()));
	}

	@Operation(summary = "대화 한 건")
	@GetMapping("/{threadId}")
	public ApiResponse<MentoringThreadResponse> thread(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("threadId") String threadId
	) {
		return ApiResponse.of(viewService.thread(
				parse(threadId, "요청을 찾을 수 없습니다."), principal.userId()));
	}

	/**
	 * 수락·거절(SC-21).
	 *
	 * <p><b>거절에만 영수증이 필요하다.</b> 컨트랙트가 {@code decline()} 을 멘토 본인만 부르게
	 * 막는다 — 접근제어가 없으면 아무나 남의 요청을 취소시켜 멘토 수입을 막을 수 있다.
	 */
	@Operation(summary = "수락·거절")
	@PostMapping("/{threadId}/respond")
	public ApiResponse<MentoringThreadResponse> respond(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("threadId") String threadId,
			@Valid @RequestBody RespondRequest request
	) {
		long id = parse(threadId, "요청을 찾을 수 없습니다.");
		if (Boolean.TRUE.equals(request.accept())) {
			threadService.accept(principal.userId(), id);
		} else {
			if (request.txHash() == null) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "반환 영수증이 필요합니다.");
			}
			threadService.decline(principal.userId(), id, request.txHash());
		}
		return ApiResponse.of(viewService.thread(id, principal.userId()));
	}

	/** 답변(SC-22). <b>이 순간 예치금이 멘토에게 넘어간다.</b> */
	@Operation(summary = "답변")
	@PostMapping("/{threadId}/answer")
	public ApiResponse<MentoringThreadResponse> answer(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("threadId") String threadId,
			@Valid @RequestBody AnswerRequest request
	) {
		long id = parse(threadId, "요청을 찾을 수 없습니다.");
		threadService.answer(principal.userId(), id, request.text());
		return ApiResponse.of(viewService.thread(id, principal.userId()));
	}

	@Operation(summary = "답변 평가")
	@PostMapping("/{threadId}/rate")
	public ApiResponse<MentoringThreadResponse> rate(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("threadId") String threadId,
			@Valid @RequestBody RateRequest request
	) {
		long id = parse(threadId, "요청을 찾을 수 없습니다.");
		threadService.rate(principal.userId(), id, request.helpful());
		return ApiResponse.of(viewService.thread(id, principal.userId()));
	}

	@Operation(summary = "공개 아카이브 동의")
	@PostMapping("/{threadId}/archive")
	public ApiResponse<MentoringThreadResponse> archive(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("threadId") String threadId,
			@Valid @RequestBody ArchiveRequest request
	) {
		long id = parse(threadId, "요청을 찾을 수 없습니다.");
		threadService.archive(principal.userId(), id, request.archived());
		return ApiResponse.of(viewService.thread(id, principal.userId()));
	}

	/** 숫자가 아니면 <b>404</b> 다. 400 을 주면 「번호 형식은 맞다」가 새어 나간다. */
	private static long parse(String value, String message) {
		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, message);
		}
	}
}
