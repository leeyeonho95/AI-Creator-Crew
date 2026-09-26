package com.ssafy.aicc.common.security;

/**
 * 서명·발급자·대상·종류 검증을 통과한 Access Token 의 내용.
 *
 * <p>역할과 상태는 문자열이다. 업무 enum 은 Identity 소유라 {@code shared} 에 둘 수 없다.
 *
 * @param sessionId Access Token 에서는 선택 클레임이다. 없으면 null
 */
public record VerifiedAccessToken(long userId, String role, String status, String sessionId) {
}
