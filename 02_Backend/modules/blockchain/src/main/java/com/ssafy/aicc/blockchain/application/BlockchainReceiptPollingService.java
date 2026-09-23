package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.config.BlockchainProperties;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "aicc.blockchain.polling", name = "enabled", havingValue = "true")
public class BlockchainReceiptPollingService {

	private static final Logger log = LoggerFactory.getLogger(BlockchainReceiptPollingService.class);

	private final BlockchainReceiptService receiptService;
	private final BlockchainReceiptPollingTransaction pollingTransaction;
	private final BlockchainProperties properties;

	public BlockchainReceiptPollingService(
			BlockchainReceiptService receiptService,
			BlockchainReceiptPollingTransaction pollingTransaction,
			BlockchainProperties properties
	) {
		this.receiptService = receiptService;
		this.pollingTransaction = pollingTransaction;
		this.properties = properties;
	}

	@Scheduled(
			fixedDelayString = "${aicc.blockchain.polling.fixed-delay:10s}",
			initialDelayString = "${aicc.blockchain.polling.fixed-delay:10s}"
	)
	public void poll() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		OffsetDateTime nextRetryAt = now.plus(properties.polling().fixedDelay());
		for (String requestId : pollingTransaction.findCandidates(now, properties.polling().batchSize())) {
			if (!pollingTransaction.reserve(requestId, now, nextRetryAt)) {
				continue;
			}
			try {
				receiptService.refresh(requestId);
			} catch (RuntimeException exception) {
				log.warn("Blockchain receipt polling failed. requestId={}, errorType={}",
						requestId, exception.getClass().getSimpleName());
			}
		}
	}
}
