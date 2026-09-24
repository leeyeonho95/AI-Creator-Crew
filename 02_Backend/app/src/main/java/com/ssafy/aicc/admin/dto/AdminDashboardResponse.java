package com.ssafy.aicc.admin.dto;

import java.time.OffsetDateTime;
import java.util.List;

import com.ssafy.aicc.admin.dto.AdminStyleStatResponse;

/**
 * {@code GET /api/admin/dashboard}. 프론트 {@code AdminDashboardSchema} 와 1:1 이다(SC-29).
 *
 * <p>이 화면은 <b>대기열을 비우러 오는 자리</b>다. 그래서 queue 가 맨 위에 온다.
 */
public record AdminDashboardResponse(
		Queue queue,
		Today today,
		List<AdminStyleStatResponse> styles,
		List<Suspect> abuse,
		Season season,
		/** 응답하지 않아 칸을 비운 조각(결정 #37 §3.2) — IDENTITY·ARTWORK·EVALUATION·STUDIO. 비어 있으면 전부 모았다 */
		List<String> unavailable
) {

	/**
	 * @param reports 신고 수. <b>신고 표가 없어 늘 0 이다</b> - 작품 상세에 신고 버튼부터 없다
	 * @param appeals 이의신청 수. <b>표가 없어 늘 0 이다</b>
	 */
	/** review·appeals 는 Artwork 조각이 응답하지 않았으면 null 이다(0 으로 지어내지 않는다) */
	public record Queue(Long review, long reports, Long appeals) {
	}

	/** 주인 조각(업로드 Artwork, 세션 Evaluation, 생성 Studio)이 응답하지 않은 칸은 null 이다 */
	public record Today(long signups, Long uploads, Long sessions, Long generates) {
	}

	/** @param reason 판정 근거를 <b>문장으로</b> 준다. 라벨만으로는 판단을 못 한다 */
	public record Suspect(String handle, String nickname, String reason, String status) {
	}

	/**
	 * 시즌.
	 *
	 * <p><b>시즌 표가 없다.</b> 번호는 KST 기준 현재 월을 {@code YYYYMM} 으로 쓴다 - 시즌이
	 * 「스타일 x 월」이므로 월이 곧 시즌이고, 임의의 기준점을 정하지 않아도 된다.
	 * 봉인하는 쪽이 생기면 <b>같은 규칙을 써야</b> 화면과 체인의 번호가 맞는다.
	 *
	 * @param daysLeft 마감까지 남은 날짜 수. 날짜 단위로 센다 - 시각으로 자르면 9월 23일에
	 *                 「7일」이 되는데 사람은 10월 1일까지를 8일로 읽는다
	 * @param sealAt   다음 달 1일 00:00 KST. 월 경계는 <b>배타적</b>이다(dev 의 Seal_Month_Boundary)
	 */
	public record Season(int no, long daysLeft, OffsetDateTime sealAt) {
	}
}
