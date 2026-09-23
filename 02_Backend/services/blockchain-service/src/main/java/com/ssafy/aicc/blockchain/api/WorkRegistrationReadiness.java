package com.ssafy.aicc.blockchain.api;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.WorkRegistrationConfirmationProjection;

@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-registration.enabled"}, havingValue = "true")
class WorkRegistrationReadiness {
	WorkRegistrationReadiness(ObjectProvider<WorkRegistrationConfirmationProjection> projection) {
		if (projection.getIfUnique() == null) {
			throw new IllegalStateException(
					"Work registration needs an Artwork confirmation projection before its worker is enabled");
		}
	}
}
