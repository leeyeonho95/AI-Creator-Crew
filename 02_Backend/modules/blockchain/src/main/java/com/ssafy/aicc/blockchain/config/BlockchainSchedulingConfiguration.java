package com.ssafy.aicc.blockchain.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "aicc.blockchain.polling", name = "enabled", havingValue = "true")
public class BlockchainSchedulingConfiguration {
}
