package com.ssafy.aicc.identity.token;

import java.time.Duration;
import java.util.Optional;

public interface RefreshSessionStore {

	void save(RefreshSession session, Duration ttl);

	Optional<RefreshSession> find(String sessionId);

	boolean rotate(RefreshSession expected, String newTokenId, Duration ttl);

	void revoke(String sessionId);
}
