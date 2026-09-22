package com.ssafy.aicc.studio.application;

import java.util.Optional;

/**
 * 한국어 프롬프트를 영어로 옮긴다.
 *
 * <p><b>SDXL 의 텍스트 인코더는 영어 전용이다.</b> 한글을 그대로 넣으면 토큰이 잡음이 되어
 * 사용자가 쓴 것과 무관한 그림이 나온다. 실제로 그랬다 — 「딸기 먹는 귀여운 곰돌이」로 만든
 * 그림을 CLIP 이 「인물·프로필 · 노인 · 어린이」로 읽었다.
 *
 * <p>큐 계약도 같은 말을 한다({@code 05_ML/worker/README.md} §5).
 * <blockquote>{@code prompt} 는 <b>영어</b>다. 한국어는 {@code coach.*} 가 먼저 옮긴다.</blockquote>
 *
 * <p>비어 있으면 <b>옮기지 못했다</b>는 뜻이다. 부르는 쪽이 원문을 그대로 보낼지 거절할지
 * 정한다 — 이 포트는 판단하지 않는다.
 */
public interface PromptTranslationPort {

	Optional<String> toEnglish(String korean);
}
