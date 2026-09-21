package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ssafy.aicc.studio.application.StudioJobReaper;

/**
 * 데드라인을 넘긴 잡의 홀드 해제(설계 문서 6절).
 *
 * <p>없으면 토큰이 영원히 잡힌 채로 남는다. 터널이 끊겨 결과가 아예 오지 않는 경우가 그것이고,
 * 프론트의 「토큰은 곧 돌아옵니다」를 실제로 지키는 것이 이 클래스다.
 *
 * <p>주기 실행은 끈 채로 직접 부른다. 켜 두면 다른 테스트가 만든 잡을 EXPIRED로 바꿔 버린다.
 */
@Import(TestcontainersConfiguration.class)
// 리퍼는 app/src/test/resources/application.properties 에서 전역으로 꺼져 있다.
// 여기 properties 로 또 쓰면 값은 같은데 컨텍스트 캐시 키만 갈라져 기동이 한 번 더 든다.
@SpringBootTest
class StudioJobReaperTests {

	@Autowired
	private StudioJobReaper reaper;

	@Autowired
	private JdbcClient jdbc;

	private long userId;

	@BeforeEach
	void seed() {
		// 닉네임은 2~12자다(ck_users_nickname_length). 유일해야 하므로 짧은 임의 꼬리를 붙인다.
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", "rp-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void expiresAJobPastItsDeadlineAndReleasesTheHold() {
		UUID jobId = insertJob("QUEUED", Instant.now().minusSeconds(120));

		assertThat(reaper.reap()).isEqualTo(1);

		Map<String, Object> job = job(jobId);
		assertThat(job.get("status")).isEqualTo("EXPIRED");
		// 화면이 읽는 코드다. 사용자에게는 실패와 같지만 GPU 가 손도 대지 않은 경우다.
		assertThat(job.get("error_code")).isEqualTo("GEN_TIMEOUT");
		assertThat(job.get("completed_at")).isNotNull();
		assertThat(activeHold()).isZero();
	}

	/** 아직 시간이 남은 잡은 건드리지 않는다. 8.6초짜리 작업을 죽이면 안 된다. */
	@Test
	void leavesAJobThatStillHasTime() {
		UUID jobId = insertJob("QUEUED", Instant.now().plusSeconds(60));

		assertThat(reaper.reap()).isZero();

		assertThat(job(jobId).get("status")).isEqualTo("QUEUED");
		assertThat(activeHold()).isEqualTo(3);
	}

	/** 이미 끝난 잡은 다시 집지 않는다. 집으면 성공한 잡이 만료로 뒤집힌다. */
	@Test
	void leavesFinishedJobsAlone() {
		UUID succeeded = insertJob("QUEUED", Instant.now().minusSeconds(200));
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'SUCCEEDED', completed_at = CURRENT_TIMESTAMP"
						+ " WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", succeeded.toString()).update();

		assertThat(reaper.reap()).isZero();

		assertThat(job(succeeded).get("status")).isEqualTo("SUCCEEDED");
	}

	/** 두 번 돌려도 같은 잡을 두 번 내리지 않는다. 15초마다 도는 스케줄이 멱등해야 한다. */
	@Test
	void isIdempotentAcrossRuns() {
		insertJob("QUEUED", Instant.now().minusSeconds(120));

		assertThat(reaper.reap()).isEqualTo(1);
		assertThat(reaper.reap()).isZero();
	}

	/** RUNNING 도 데드라인을 넘기면 내린다. 워커가 집어 놓고 죽은 경우다. */
	@Test
	void expiresRunningJobsToo() {
		UUID jobId = insertJob("RUNNING", Instant.now().minusSeconds(120));

		assertThat(reaper.reap()).isEqualTo(1);

		assertThat(job(jobId).get("status")).isEqualTo("EXPIRED");
	}

	private UUID insertJob(String status, Instant deadlineAt) {
		UUID requestId = UUID.randomUUID();
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, negative,"
						+ " aspect, resolution, output_key, status, hold_amount, deadline_at, created_at)"
						+ " VALUES (CAST(:requestId AS uuid), :userId, 'sdxl-base', 'a cat', '', '1:1', 1024,"
						+ " :outputKey, :status, 3, :deadlineAt, :createdAt)")
				.param("requestId", requestId.toString())
				.param("userId", userId)
				.param("outputKey", "works/" + userId + "/" + requestId + ".png")
				.param("status", status)
				.param("deadlineAt", OffsetDateTime.ofInstant(deadlineAt, ZoneOffset.UTC))
				.param("createdAt", OffsetDateTime.ofInstant(deadlineAt.minusSeconds(90), ZoneOffset.UTC))
				.update();
		return requestId;
	}

	private Map<String, Object> job(UUID jobId) {
		return jdbc.sql("SELECT * FROM studio_generate_jobs WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", jobId.toString())
				.query()
				.singleRow();
	}

	private long activeHold() {
		return jdbc.sql("SELECT coalesce(sum(hold_amount), 0) FROM studio_generate_jobs"
						+ " WHERE user_id = :id AND status IN ('QUEUED', 'RUNNING', 'SUCCEEDED')"
						+ " AND settled_at IS NULL")
				.param("id", userId)
				.query(Long.class).single();
	}
}
