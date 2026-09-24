package com.ssafy.aicc.artwork.registration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"remote.enabled", "work-registration.enabled"}, havingValue = "true")
class RemoteWorkRegistrationSchedulingConfiguration {
}
