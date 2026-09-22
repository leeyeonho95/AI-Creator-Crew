package com.ssafy.aicc.blockchain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.AccruedRewardBackfillService;
import com.ssafy.aicc.blockchain.application.RewardBackfillReport;

/**
 * 가입 보상 소급 진입점. <b>일회성이다.</b>
 *
 * <p>운영 API 로 열지 않는다. 다시 쓸 일이 없어야 정상인 기능에 상시 경로를 두면, 그 경로가
 * 남아 있다는 이유로 다음에도 같은 방식으로 때우게 된다.
 *
 * <p>{@code @Profile("local")} 도 쓸 수 없다 — 배포 dev 스택은 {@code prod} 프로파일로 뜬다
 * (`06_Infra/docker-compose.dev.yml`). 그래서 환경변수 하나로 켜고, 기동할 때 한 번 돌고,
 * 끝나면 변수를 지운다.
 *
 * <pre>
 * cd /srv/a302/dev
 * # .env 에 BACKFILL_ACCRUED_ENABLED=true 를 넣고
 * docker compose --env-file .env --env-file .tags -p a302-dev \
 *   -f docker-compose.yml -f docker-compose.dev.yml up -d --no-deps backend
 * docker logs -f a302-dev-backend-1 | grep 소급
 * # 끝나면 .env 에서 그 줄을 지우고 다시 올린다
 * </pre>
 *
 * <p>세션 보상은 {@link SessionRewardBackfillRunner} 가 따로 맡는다 — 한도 때문에 여러 날에
 * 걸쳐 돌려야 해서 켜고 끄는 시점이 다르다.
 *
 * <p>기동을 막지 않는다. 소급이 실패해도 애플리케이션은 떠야 한다 — 보상은 나중에 다시
 * 돌리면 되지만 서비스가 안 뜨는 것은 그 사이 모든 것을 멈춘다.
 */
/*
 * 두 값이 모두 true 여야 뜬다. 스위치만 켜면 백필 서비스가 없어서(그쪽도 조건부 빈이다)
 * 의존성을 못 찾고 컨텍스트가 죽는다 — 소급을 해 보려다 서버를 못 띄우게 된다.
 * WorkRegistrationReconciliationWorker 가 같은 이유로 같은 모양을 쓴다.
 */
@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain",
		name = {"enabled", "backfill.accrued-enabled"},
		havingValue = "true")
public class RewardBackfillRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(RewardBackfillRunner.class);

	/** 한 회차에 보내는 최대 건수. 가입 보상은 한도가 없어 넉넉히 둔다. */
	private static final int LIMIT = 200;

	private final AccruedRewardBackfillService accruedBackfillService;

	public RewardBackfillRunner(AccruedRewardBackfillService accruedBackfillService) {
		this.accruedBackfillService = accruedBackfillService;
	}

	@Override
	public void run(ApplicationArguments args) {
		try {
			RewardBackfillReport report = accruedBackfillService.run(LIMIT);
			if (!report.hasRemaining()) {
				log.info("가입 보상 소급 대상이 없다. BACKFILL_ACCRUED_ENABLED 를 지워도 된다");
			}
		} catch (RuntimeException exception) {
			log.error("가입 보상 소급이 통째로 실패했다 — 애플리케이션은 계속 뜬다", exception);
		}
	}
}
