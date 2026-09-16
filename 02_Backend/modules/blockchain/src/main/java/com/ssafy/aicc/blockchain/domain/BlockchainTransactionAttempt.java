package com.ssafy.aicc.blockchain.domain;

import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "blockchain_transaction_attempts")
public class BlockchainTransactionAttempt {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "blockchain_request_id", nullable = false)
	private Long blockchainRequestId;

	@Column(name = "attempt_no", nullable = false)
	private int attemptNo;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private BlockchainAttemptStatus status;

	@Column(name = "chain_id", nullable = false)
	private long chainId;

	@Column(name = "contract_address", length = 100)
	private String contractAddress;

	@Column(name = "tx_hash", length = 100)
	private String txHash;

	private Long nonce;

	@Column(name = "replaced_attempt_id")
	private Long replacedAttemptId;

	@Column(name = "block_number")
	private Long blockNumber;

	@Column(name = "block_hash", length = 100)
	private String blockHash;

	@Column(name = "confirmation_count", nullable = false)
	private int confirmationCount;

	@Column(name = "error_code", length = 100)
	private String errorCode;

	@Column(name = "error_message", length = 500)
	private String errorMessage;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@Column(name = "submitted_at")
	private OffsetDateTime submittedAt;

	@Column(name = "confirmed_at")
	private OffsetDateTime confirmedAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	protected BlockchainTransactionAttempt() {
	}

	private BlockchainTransactionAttempt(Long blockchainRequestId, int attemptNo, long chainId) {
		if (blockchainRequestId == null) {
			throw new IllegalArgumentException("blockchainRequestId must not be null");
		}
		if (attemptNo <= 0) {
			throw new IllegalArgumentException("attemptNo must be greater than zero");
		}
		if (chainId <= 0) {
			throw new IllegalArgumentException("chainId must be greater than zero");
		}
		this.blockchainRequestId = blockchainRequestId;
		this.attemptNo = attemptNo;
		this.chainId = chainId;
		this.status = BlockchainAttemptStatus.CREATED;
	}

	public static BlockchainTransactionAttempt create(Long blockchainRequestId, int attemptNo, long chainId) {
		return new BlockchainTransactionAttempt(blockchainRequestId, attemptNo, chainId);
	}

	public Long getId() {
		return id;
	}

	public Long getBlockchainRequestId() {
		return blockchainRequestId;
	}

	public int getAttemptNo() {
		return attemptNo;
	}

	public BlockchainAttemptStatus getStatus() {
		return status;
	}

	public long getChainId() {
		return chainId;
	}

	public String getContractAddress() {
		return contractAddress;
	}

	public String getTxHash() {
		return txHash;
	}

	public Long getNonce() {
		return nonce;
	}

	public Long getReplacedAttemptId() {
		return replacedAttemptId;
	}

	public Long getBlockNumber() {
		return blockNumber;
	}

	public String getBlockHash() {
		return blockHash;
	}

	public int getConfirmationCount() {
		return confirmationCount;
	}

	public String getErrorCode() {
		return errorCode;
	}

	public String getErrorMessage() {
		return errorMessage;
	}

	public long getVersion() {
		return version;
	}

	public void markSubmitted(String txHash, OffsetDateTime submittedAt) {
		requireCreated();
		if (txHash == null || txHash.isBlank()) {
			throw new IllegalArgumentException("txHash must not be blank");
		}
		if (submittedAt == null) {
			throw new IllegalArgumentException("submittedAt must not be null");
		}
		this.txHash = txHash;
		this.submittedAt = submittedAt;
		this.status = BlockchainAttemptStatus.SUBMITTED;
	}

	public void markRejected(String errorCode) {
		requireCreated();
		this.errorCode = errorCode;
		this.status = BlockchainAttemptStatus.REJECTED;
	}

	public void markUnknown(String errorCode) {
		requireCreated();
		this.errorCode = errorCode;
		this.status = BlockchainAttemptStatus.UNKNOWN;
	}

	public void markPending(
			long blockNumber,
			String blockHash,
			String contractAddress,
			int confirmationCount
	) {
		requireReceiptTrackable();
		applyReceipt(blockNumber, blockHash, contractAddress, confirmationCount);
		this.status = BlockchainAttemptStatus.PENDING;
	}

	public void markConfirmed(
			long blockNumber,
			String blockHash,
			String contractAddress,
			int confirmationCount,
			OffsetDateTime confirmedAt
	) {
		requireReceiptTrackable();
		applyReceipt(blockNumber, blockHash, contractAddress, confirmationCount);
		this.confirmedAt = requireValue(confirmedAt, "confirmedAt");
		this.status = BlockchainAttemptStatus.CONFIRMED;
	}

	public void markVoided(
			long blockNumber,
			String blockHash,
			String contractAddress,
			String errorCode
	) {
		requireReceiptTrackable();
		applyReceipt(blockNumber, blockHash, contractAddress, 1);
		this.errorCode = requireText(errorCode, "errorCode");
		this.status = BlockchainAttemptStatus.VOIDED;
	}

	private void requireCreated() {
		if (status != BlockchainAttemptStatus.CREATED) {
			throw new IllegalStateException(
					"blockchain attempt status must be CREATED but was " + status);
		}
	}

	private void requireReceiptTrackable() {
		if (status != BlockchainAttemptStatus.SUBMITTED && status != BlockchainAttemptStatus.PENDING) {
			throw new IllegalStateException(
					"blockchain attempt status must be SUBMITTED or PENDING but was " + status);
		}
	}

	private void applyReceipt(
			long blockNumber,
			String blockHash,
			String contractAddress,
			int confirmationCount
	) {
		if (blockNumber < 0) {
			throw new IllegalArgumentException("blockNumber must not be negative");
		}
		if (confirmationCount < 0) {
			throw new IllegalArgumentException("confirmationCount must not be negative");
		}
		this.blockNumber = blockNumber;
		this.blockHash = requireText(blockHash, "blockHash");
		this.contractAddress = requireText(contractAddress, "contractAddress");
		this.confirmationCount = confirmationCount;
	}

	private static String requireText(String value, String field) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(field + " must not be blank");
		}
		return value;
	}

	private static <T> T requireValue(T value, String field) {
		if (value == null) {
			throw new IllegalArgumentException(field + " must not be null");
		}
		return value;
	}
}
