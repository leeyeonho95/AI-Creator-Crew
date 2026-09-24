package com.ssafy.aicc.identity.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 가입 보상 전달 감시(6단계 정책 10). 지갑을 연결하면 가입 보상 이벤트({@code identity.wallet-linked.v1})가 outbox 에 PENDING 으로
 * 쌓이고 relay 가 Blockchain Service 로 넘긴다. <b>10분이 지나도 PENDING 인 행</b>이 있으면 relay·Blockchain Service·수신부 중 하나가
 * 막힌 것이다 — 사용자는 보상을 못 받은 채 기다린다.
 *
 * <p>이 클래스는 고치지 않는다. 세고, 상태가 바뀔 때(정상 → 지연, 지연 → 해소) 한 번씩 로그를 남긴다. 운영 알림은 인프라 감시 Job 이
 * 내부 API({@code GET /internal/v1/ops/signup-rewards/overdue})를 읽어 상태가 바뀔 때만 보낸다(06_Infra/Jenkinsfile.signup-reward-watch).
 */
@Component
public class SignupRewardWatch {

	private static final Logger log = LoggerFactory.getLogger(SignupRewardWatch.class);

	private final JdbcClient jdbc;
	private final Clock clock;
	private final Duration threshold;
	/** 마지막으로 본 지연 건수. 상태가 바뀔 때만 로그를 남기려고 둔다(프로세스마다 따로다) */
	private volatile long lastOverdue;

	SignupRewardWatch(JdbcClient jdbc, Clock clock,
			@Value("${aicc.identity.signup-reward-watch.threshold:10m}") Duration threshold) {
		this.jdbc = jdbc;
		this.clock = clock;
		this.threshold = threshold;
	}

	public Snapshot snapshot() {
		OffsetDateTime cutoff = OffsetDateTime.ofInstant(clock.instant().minus(threshold), ZoneOffset.UTC);
		return jdbc.sql("""
						SELECT count(*) FILTER (WHERE status = 'PENDING' AND occurred_at < :cutoff) AS overdue,
						       min(occurred_at) FILTER (WHERE status = 'PENDING' AND occurred_at < :cutoff) AS oldest,
						       count(*) FILTER (WHERE status = 'FAILED') AS failed
						  FROM identity_outbox
						 WHERE event_type = :eventType AND status IN ('PENDING', 'FAILED')
						""")
				.param("cutoff", cutoff)
				.param("eventType", IdentityOutbox.WALLET_LINKED)
				.query((rs, row) -> {
					OffsetDateTime oldest = rs.getObject("oldest", OffsetDateTime.class);
					return new Snapshot(rs.getLong("overdue"), oldest == null ? null : oldest.toInstant(),
							rs.getLong("failed"), threshold.toMinutes());
				})
				.single();
	}

	/** 주기 점검. 정상 → 지연이면 경고, 지연 → 해소면 알림 로그를 한 번 남긴다 */
	public Snapshot check() {
		Snapshot now = snapshot();
		if (now.overdue() > 0 && lastOverdue == 0) {
			log.warn("SIGNUP_REWARD_PENDING_OVERDUE 가입 보상이 {}분 넘게 전달되지 않았다 overdue={} oldest={} failed={}",
					now.thresholdMinutes(), now.overdue(), now.oldestOccurredAt(), now.failed());
		} else if (now.overdue() == 0 && lastOverdue > 0) {
			log.info("SIGNUP_REWARD_PENDING_RECOVERED 지연된 가입 보상이 모두 전달됐다 failed={}", now.failed());
		}
		lastOverdue = now.overdue();
		return now;
	}

	/**
	 * @param overdue          {@code thresholdMinutes} 넘게 PENDING 인 가입 보상 수. 0 이면 정상
	 * @param oldestOccurredAt 그중 가장 오래된 것. 없으면 null
	 * @param failed           재시도해도 소용없어 멈춘(FAILED) 가입 보상 수. 운영자가 원인을 본다
	 */
	public record Snapshot(long overdue, Instant oldestOccurredAt, long failed, long thresholdMinutes) {
	}
}
