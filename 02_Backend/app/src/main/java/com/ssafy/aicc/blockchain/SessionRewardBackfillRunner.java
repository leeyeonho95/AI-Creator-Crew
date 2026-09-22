package com.ssafy.aicc.blockchain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.RewardBackfillReport;
import com.ssafy.aicc.blockchain.application.SessionRewardBackfillService;

/**
 * 투표 세션 보상 소급 진입점.
 *
 * <p>가입 보상({@link RewardBackfillRunner})과 스위치를 나눈 이유는 <b>돌리는 횟수가 다르기
 * 때문</b>이다. 가입 보상은 한 번이면 끝나지만 세션 보상은 주소당 하루 100 CREW 한도가 있어
 * 밀린 양에 따라 여러 날 돌려야 한다. dev 기준 한 지갑이 246 CREW 라 최소 사흘이다.
 *
 * <p>날짜별 계획을 세우지 않는다. 켜 둔 채로 하루 한 번 backend 를 다시 올리면
 * {@link SessionRewardBackfillService} 가 그날 예산만큼 보내고 멈춘다. 로그에
 * 「대상이 없다」가 나오면 그때 변수를 지운다.
 *
 * <pre>
 * cd /srv/a302/dev
 * # .env 에 BACKFILL_SESSION_ENABLED=true 를 넣고
 * docker compose --env-file .env --env-file .tags -p a302-dev \
 *   -f docker-compose.yml -f docker-compose.dev.yml up -d --no-deps backend
 * docker logs a302-dev-backend-1 | grep 소급
 * </pre>
 */
/* 두 값이 모두 true 여야 뜬다. 이유는 {@link RewardBackfillRunner} 와 같다. */
@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain",
		name = {"enabled", "backfill.session-enabled"},
		havingValue = "true")
public class SessionRewardBackfillRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(SessionRewardBackfillRunner.class);

	/**
	 * 한 회차에 검토하는 최대 건수. 한도 때문에 실제로 보내는 것은 이보다 적다 — 들어가지
	 * 않는 것은 제출하지 않고 다음 날로 넘긴다.
	 */
	private static final int LIMIT = 500;

	private final SessionRewardBackfillService sessionBackfillService;

	public SessionRewardBackfillRunner(SessionRewardBackfillService sessionBackfillService) {
		this.sessionBackfillService = sessionBackfillService;
	}

	@Override
	public void run(ApplicationArguments args) {
		try {
			RewardBackfillReport report = sessionBackfillService.run(LIMIT);
			if (!report.hasRemaining()) {
				log.info("세션 보상 소급 대상이 없다. BACKFILL_SESSION_ENABLED 를 지워도 된다");
			}
		} catch (RuntimeException exception) {
			log.error("세션 보상 소급이 통째로 실패했다 — 애플리케이션은 계속 뜬다", exception);
		}
	}
}
