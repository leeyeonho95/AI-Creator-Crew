package com.ssafy.aicc.mentoring.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "aicc.blockchain", name = {"remote.enabled", "mentoring-release.enabled"},
		havingValue = "true")
class RemoteMentoringSchedulingConfiguration {
}
