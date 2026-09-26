package com.ssafy.aicc.migrator;

import java.util.Map;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;

/**
 * 배포 전에 한 번 도는 migration 단계(6단계 정책 5). app·서비스는 런타임에 DDL 을 돌리지 않고({@code FLYWAY_ENABLED=false}), 이
 * 실행 파일이 migration 전용 계정(스키마 소유자)으로 적용한 뒤 끝난다. 끝나면 서비스들이 제한된 런타임 계정으로 뜬다.
 *
 * <p>대상은 둘이다. migration SQL 의 정본은 옮기지 않았다 — 빌드할 때 두 폴더를 그대로 담는다.
 * <ul>
 *   <li>{@code app} — 공용 DB. app 의 {@code db/migration}(V1~). 검색 경로는 app 과 같다(뒤 migration 이 옮겨 간 표를 이름만으로
 *       부른다). 이력 표는 지금처럼 {@code public.flyway_schema_history} 다</li>
 *   <li>{@code blockchain} — Blockchain Service 전용 DB. blockchain-service 의 {@code db/migration}(V1~)</li>
 * </ul>
 *
 * <p>환경변수: {@code MIGRATION_TARGET}(app|blockchain), {@code MIGRATION_DB_URL}, {@code MIGRATION_DB_USERNAME},
 * {@code MIGRATION_DB_PASSWORD}. 비밀값에는 기본값을 두지 않는다. 적용이 실패하면 0 이 아닌 종료 코드로 끝나 배포가 멈춘다.
 */
public final class DbMigrator {

	/** app 의 application-prod·local 과 같은 검색 경로 */
	static final String APP_SCHEMAS = "public,identity,artwork,evaluation,studio,mentoring";

	private DbMigrator() {
	}

	public static void main(String[] args) {
		Map<String, String> env = System.getenv();
		MigrateResult result = migrate(
				required(env, "MIGRATION_TARGET"),
				required(env, "MIGRATION_DB_URL"),
				required(env, "MIGRATION_DB_USERNAME"),
				required(env, "MIGRATION_DB_PASSWORD"));
		System.out.printf("migration 완료: 대상=%s 적용=%d 현재 버전=%s%n",
				env.get("MIGRATION_TARGET"), result.migrationsExecuted, result.targetSchemaVersion);
	}

	/**
	 * @param url app 대상이면 검색 경로({@code currentSchema})가 없을 때 붙인다
	 */
	public static MigrateResult migrate(String target, String url, String username, String password) {
		String location;
		String jdbcUrl = url;
		switch (target) {
			case "app" -> {
				location = "classpath:db/app";
				if (!url.contains("currentSchema=")) {
					jdbcUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + APP_SCHEMAS;
				}
			}
			case "blockchain" -> location = "classpath:db/blockchain";
			default -> throw new IllegalArgumentException("MIGRATION_TARGET must be app or blockchain: " + target);
		}
		Flyway flyway = Flyway.configure()
				.dataSource(jdbcUrl, username, password)
				.locations(location)
				.validateMigrationNaming(true)
				// 이미 적용된 이력과 체크섬이 다르면 멈춘다. 적용된 파일을 고치지 않는다(V1~ 이력 보존)
				.validateOnMigrate(true)
				.cleanDisabled(true)
				.load();
		return flyway.migrate();
	}

	private static String required(Map<String, String> env, String name) {
		String value = env.get(name);
		if (value == null || value.isBlank()) {
			throw new IllegalStateException(name + " is required");
		}
		return value;
	}
}
