package com.ssafy.aicc.blockchain;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class WorkRegistrationReconciliationRepository {

	private final JdbcClient jdbcClient;

	public WorkRegistrationReconciliationRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	public List<Long> findMissingRequestArtworkIds(long afterArtworkId, int limit) {
		return jdbcClient.sql("""
				SELECT artwork.id
				FROM artworks artwork
				WHERE artwork.id > :afterArtworkId
				  AND artwork.status = 'ACTIVE'
				  AND artwork.hidden = false
				  AND artwork.onchain_work_id IS NULL
				  AND NOT EXISTS (
				      SELECT 1
				      FROM blockchain_requests request
				      WHERE request.request_type = 'WORK_REGISTRATION'
				        AND request.reference_type = 'ARTWORK'
				        AND request.reference_id = CAST(artwork.id AS varchar)
				  )
				ORDER BY artwork.id
				LIMIT :limit
				""")
				.param("afterArtworkId", afterArtworkId)
				.param("limit", limit)
				.query(Long.class)
				.list();
	}

	public List<Long> findRemoteCandidateArtworkIds(long afterArtworkId, int limit) {
		return jdbcClient.sql("""
				SELECT id
				FROM artworks
				WHERE id > :afterArtworkId
				  AND status = 'ACTIVE'
				  AND hidden = false
				  AND onchain_work_id IS NULL
				ORDER BY id
				LIMIT :limit
				""")
				.param("afterArtworkId", afterArtworkId)
				.param("limit", limit)
				.query(Long.class)
				.list();
	}

	public List<ConfirmedProjectionCandidate> findMissingConfirmedProjections(long afterRequestId, int limit) {
		return jdbcClient.sql("""
				SELECT request.id, request.request_id
				FROM blockchain_requests request
				JOIN artworks artwork ON CAST(artwork.id AS varchar) = request.reference_id
				WHERE request.id > :afterRequestId
				  AND request.request_type = 'WORK_REGISTRATION'
				  AND request.reference_type = 'ARTWORK'
				  AND request.status = 'CONFIRMED'
				  AND artwork.onchain_work_id IS NULL
				ORDER BY request.id
				LIMIT :limit
				""")
				.param("afterRequestId", afterRequestId)
				.param("limit", limit)
				.query((rs, rowNum) -> new ConfirmedProjectionCandidate(
						rs.getLong("id"), rs.getString("request_id")))
				.list();
	}

	public record ConfirmedProjectionCandidate(long requestDbId, String requestId) {
	}
}
