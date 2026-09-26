package com.ssafy.aicc.common.security;

/**
 * Identity 밖 서비스의 인증 주체. 역할은 권한({@code ROLE_*})으로도 들어간다.
 */
public record AccessTokenPrincipal(Long userId, String role) implements AuthenticatedPrincipal {
}
