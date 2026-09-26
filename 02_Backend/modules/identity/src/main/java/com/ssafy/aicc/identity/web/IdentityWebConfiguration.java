package com.ssafy.aicc.identity.web;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import com.ssafy.aicc.identity.google.GoogleOAuthProperties;
import com.ssafy.aicc.identity.kakao.KakaoOAuthProperties;
import com.ssafy.aicc.identity.ssafy.SsafyOAuthProperties;

/**
 * Identity 웹 계층(OAuth 로그인·인증 Cookie)의 설정 바인딩.
 *
 * <p>전환기에는 {@code app} 과 Identity 서비스가 같은 컨트롤러를 쓴다. 설정을 각 실행 파일의
 * 보안 설정에 흩어 두지 않고 모듈이 직접 연다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({
		AuthCookieProperties.class,
		SsafyOAuthProperties.class,
		GoogleOAuthProperties.class,
		KakaoOAuthProperties.class
})
public class IdentityWebConfiguration {
}
