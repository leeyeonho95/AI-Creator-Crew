package com.ssafy.aicc.artwork.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
// 분석 잡을 집는 worker 는 한 실행 파일에서만 돌린다. 3b 부터 artwork-service 가 돌리고 app 은 끈다(클라이언트는 남는다 — Studio 분류)
@ConditionalOnProperty(prefix = "aicc.ai.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "aicc.ai.vocabulary", name = "sync-enabled", havingValue = "true")
public class AiVocabularySchedulingConfiguration {
}
