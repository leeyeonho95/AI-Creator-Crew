package com.ssafy.aicc.blockchain.api;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.WorkRegistrationConfirmationProjection;
import com.ssafy.aicc.blockchain.application.WorkRegistrationConfirmationOutbox;

@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-registration.enabled"}, havingValue = "true")
class WorkRegistrationReadiness {
	WorkRegistrationReadiness(
			ObjectProvider<WorkRegistrationConfirmationProjection> projection,
			ObjectProvider<WorkRegistrationConfirmationOutbox> outbox,
			@Value("${aicc.blockchain.work-confirmation.relay-enabled:false}") boolean relayEnabled
	) {
		if (projection.getIfUnique() == null && (outbox.getIfUnique() == null || !relayEnabled)) {
			throw new IllegalStateException(
					"Work registration needs a confirmation projection or an enabled outbox relay");
		}
	}
}
