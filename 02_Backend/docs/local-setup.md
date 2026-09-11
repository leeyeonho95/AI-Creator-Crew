# 백엔드 로컬 개발환경

이 문서는 팀원이 백엔드와 로컬 PostgreSQL·Redis·MinIO를 같은 조건으로 실행하기 위한 절차를 관리한다.

## 필요한 프로그램

- JDK: Eclipse Temurin 21 또는 다른 Java 21 배포판
- IntelliJ IDEA 또는 Visual Studio Code
- Docker Desktop
- pgAdmin 4
- Git

Docker Compose로 PostgreSQL을 실행하므로 Windows에 PostgreSQL Server를 직접 설치하지 않는다. Gradle Wrapper와 프로젝트 의존성을 사용하므로 Gradle과 Flyway CLI도 전역으로 설치하지 않는다.

## 로컬 구성

```text
Spring Boot
    │ JDBC
    ▼
Docker Compose의 PostgreSQL
    ▲
    │ SQL 및 데이터 확인
pgAdmin 4
```

pgAdmin 4는 DB 서버가 아니라 실행 중인 PostgreSQL에 접속하는 클라이언트이다.

## 환경 변수

환경변수 이름과 로컬 예시는 `infra/.env.example`에서 관리한다. Spring Boot의 `local` 프로필에도 같은 로컬 기본값이 있어, Compose를 예시 값 그대로 실행한 경우 별도 환경변수 없이 애플리케이션을 실행할 수 있다.

| 이름 | 설명 | 로컬 예시 |
| --- | --- | --- |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | PostgreSQL 접속 위치와 DB | `localhost`, `5432`, `aicc` |
| `DB_USERNAME` | 애플리케이션 DB 사용자 | `aicc` |
| `DB_PASSWORD` | 애플리케이션 DB 비밀번호 | 로컬 환경 파일에서 설정 |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | Redis 접속 정보 | `localhost`, `6379`, 로컬 환경 파일 참고 |

`local` 프로필의 비밀번호는 로컬 Compose에서만 쓰는 공개 예시 값이다. 운영 DB·Redis 비밀번호와 이후 추가할 서명 키는 YAML이나 Git으로 관리하는 파일에 작성하지 않고 실행 환경에서 주입한다.

## 실행 절차

### 1. PostgreSQL 실행

```powershell
cd 02_Backend\infra
Copy-Item .env.example .env
docker compose up -d
```

### 2. Spring Boot 실행

```powershell
cd 02_Backend
.\gradlew.bat :app:bootRun
```

별도 프로필을 지정하지 않으면 `local` 프로필을 사용한다. Spring Boot가 DB에 연결되면 Flyway가 아직 적용되지 않은 마이그레이션만 순서대로 실행하며 JPA는 스키마를 직접 변경하지 않고 `validate`만 수행한다.

연결 상태는 다음 주소에서 확인한다.

```text
http://localhost:8080/actuator/health
http://localhost:8080/api/system/status
http://localhost:8080/swagger-ui.html
```

`/actuator/health`는 운영 상태 확인, `/api/system/status`는 Controller → Service → Repository → PostgreSQL 연결 확인에 사용한다. Swagger UI에서는 현재 구현된 외부·내부 API 문서를 선택해 볼 수 있다.

## 자동 테스트와 로컬 컨테이너 구분

`.\gradlew.bat test`는 별도의 Testcontainers PostgreSQL을 임시로 생성한다. 테스트 ApplicationContext만 이 DB에 연결하며 테스트 종료 후 임시 컨테이너도 제거된다. `bootRun`은 `local` profile 설정에 따라 Docker Compose로 계속 실행 중인 로컬 개발용 PostgreSQL에 연결한다.

```text
bootRun → 로컬 개발용 PostgreSQL
test    → Testcontainers 임시 PostgreSQL
```

테스트 종료 후에도 로컬 개발용 PostgreSQL·Redis·MinIO가 Docker Desktop에 보이는 것은 정상이다.

### 3. pgAdmin 4 접속

| 항목 | 값 |
| --- | --- |
| Host | `localhost` |
| Port | `5432` |
| Database | `aicc` |
| Username | `aicc` |
| Password | 로컬 환경 설정 참고 |

접속 후 왼쪽 트리에서 `Servers → 등록한 서버 → Databases → aicc → Schemas → public → Tables`를 열면 현재 테이블을 볼 수 있다. `flyway_schema_history`는 Flyway 적용 이력이고, `users`와 `auth_identities`는 V1에서 생성한 서비스 테이블이다.

pgAdmin 없이 PowerShell에서도 확인할 수 있다.

```powershell
cd 02_Backend\infra
docker compose exec postgres psql -U aicc -d aicc
```

`psql`에 접속한 뒤 다음 명령을 사용한다.

```text
\dt
\d users
\d auth_identities
SELECT * FROM flyway_schema_history ORDER BY installed_rank;
\q
```

### 4. 종료

```powershell
cd 02_Backend\infra
docker compose down
```

일반적인 `docker compose down`은 DB 볼륨을 보존한다. `docker compose down -v`는 로컬 DB 데이터를 삭제하므로 DB 초기화가 필요한 경우에만 사용한다.

## 클라우드 DB 전환

배포 환경에서는 `SPRING_PROFILES_ACTIVE=prod`로 실행하고 애플리케이션 코드 대신 DB·Redis 접속 환경 변수를 변경한다. `prod` 프로필에는 접속 비밀번호의 기본값이 없으므로 실행 환경에서 반드시 주입해야 한다.

```text
로컬: DB_HOST=localhost
배포: DB_HOST=<cloud-db-host>
```

인프라 담당자는 PostgreSQL 서버, 데이터베이스, 접속 계정, 네트워크와 비밀 값 주입을 준비한다. Flyway는 준비된 데이터베이스에 애플리케이션 테이블과 제약조건을 생성한다.

로컬 테스트 데이터는 클라우드 DB로 이전하지 않는다. 필요한 기준 데이터와 데모 데이터는 별도의 초기화 방법을 정한다.

## 외부 연동 설정 예정

Storage endpoint/bucket, AI base URL과 서비스 인증, Blockchain Service base URL과 서비스 인증, 요청 timeout·재시도 설정이 필요하다. 정확한 변수명은 구현 시 고정한다. 사용자 지갑 연결이나 개인키는 로그인 실행 요건이 아니다. 공급자 비밀 값은 환경별 Secret 주입으로 관리한다.
