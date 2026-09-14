package com.ssafy.aicc.identity.application;

import com.ssafy.aicc.identity.domain.AuthProvider;

/**
 * Verifies credentials with an external identity provider and returns only the
 * verified identity required by AICC. Provider-specific request types remain in
 * adapter code and must not be persisted or logged by this port.
 *
 * @param <C> provider-specific credential or authorization result type
 */
public interface ExternalAuthenticationProvider<C> {

	AuthProvider provider();

	AuthenticatedExternalIdentity authenticate(C credentials);
}
