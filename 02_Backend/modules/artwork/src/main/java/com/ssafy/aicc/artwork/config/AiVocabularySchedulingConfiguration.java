package com.ssafy.aicc.artwork.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "aicc.ai.vocabulary", name = "sync-enabled", havingValue = "true")
public class AiVocabularySchedulingConfiguration {
}
