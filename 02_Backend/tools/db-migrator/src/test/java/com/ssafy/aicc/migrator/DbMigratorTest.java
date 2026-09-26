package com.ssafy.aicc.migrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * migration 단계가 빈 DB 에 app(V1~)·Blockchain(V1~)을 끝까지 적용하고, 다시 돌리면 아무것도 하지 않는지 본다(6단계 정책 5). 적용
 * 이력은 app 이 런타임에 쓰던 것과 같은 {@code public.flyway_schema_history} 라 이미 운영 중인 DB 에 이어서 적용된다.
 */
@Testcontainers
class DbMigratorTest {

	@Container
	static final PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

	@Test
	void appliesAppMigrationsOnceAndThenNothing() throws Exception {
		MigrateResult first = DbMigrator.migrate("app", postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		assertThat(first.success).isTrue();
		assertThat(first.migrationsExecuted).isGreaterThanOrEqualTo(54);
		/* **번호를 박지 않는다.** 전에는 "54" 로 적어 두어 migration 을 하나 더하는 것만으로
		   깨졌다(V55). 여기서 볼 것은 「끝까지 적용됐다」이지 그때의 마지막 번호가 아니다 */
		assertThat(first.targetSchemaVersion).isNotBlank();

		MigrateResult second = DbMigrator.migrate("app", postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		/* **두 번째는 아무것도 안 한다.** 이것이 이 시험의 주장이다.
		   ⚠️ {@code targetSchemaVersion} 은 적용할 것이 없으면 null 이라 두 번을 비교할 수 없다 */
		assertThat(second.migrationsExecuted).isZero();

		try (Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword()); Statement statement = connection.createStatement()) {
			ResultSet history = statement.executeQuery(
					"SELECT count(*) FROM public.flyway_schema_history WHERE success");
			history.next();
			assertThat(history.getLong(1)).isEqualTo(first.migrationsExecuted);
			ResultSet mentoring = statement.executeQuery(
					"SELECT count(*) FROM information_schema.tables WHERE table_schema = 'mentoring'");
			mentoring.next();
			assertThat(mentoring.getLong(1)).isGreaterThanOrEqualTo(5);
		}
	}

	@Test
	void appliesBlockchainMigrationsToItsOwnDatabase() throws Exception {
		try (Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword()); Statement statement = connection.createStatement()) {
			statement.execute("CREATE DATABASE blockchain_check");
		}
		String url = postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/blockchain_check$1");
		MigrateResult result = DbMigrator.migrate("blockchain", url, postgres.getUsername(), postgres.getPassword());
		assertThat(result.success).isTrue();
		assertThat(result.migrationsExecuted).isGreaterThanOrEqualTo(5);
	}

	@Test
	void refusesAnUnknownTarget() {
		assertThatThrownBy(() -> DbMigrator.migrate("studio", postgres.getJdbcUrl(), "x", "y"))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
