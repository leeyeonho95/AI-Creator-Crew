package com.ssafy.aicc.blockchain.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class InternalControllerKeyConfiguration implements WebMvcConfigurer {
	private final InternalApiKeyFilter keyFilter;

	InternalControllerKeyConfiguration(InternalApiKeyFilter keyFilter) {
		this.keyFilter = keyFilter;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new HandlerInterceptor() {
			@Override
			public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
					throws Exception {
				if (handler instanceof HandlerMethod method
						&& method.getBeanType() == BlockchainInternalController.class
						&& !keyFilter.hasValidKey(request)) {
					keyFilter.reject(response);
					return false;
				}
				return true;
			}
		});
	}
}
