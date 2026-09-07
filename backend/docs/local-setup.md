# 백엔드 로컬 개발환경

이 문서는 팀원이 백엔드와 로컬 PostgreSQL을 같은 조건으로 실행하기 위한 절차를 관리한다. 실제 프로젝트 파일이 생성된 후 검증된 명령과 값으로 갱신한다.

> 현재 Gradle Wrapper, application 설정, Compose, Flyway 파일이 없으므로 아래 명령은 아직 실행 가능한 절차가 아닌 준비 초안이다. D01/D02/D04 결정 후 파일을 생성하고 검증한다.

## 필요한 프로그램

- JDK: 버전 미정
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

아래 이름은 Spring Boot 프로젝트를 생성할 때 최종 확정한다.

| 이름 | 설명 | 로컬 예시 |
| --- | --- | --- |
| `DB_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/ai_love_it` |
| `DB_USERNAME` | 애플리케이션 DB 사용자 | `ai_love_it` |
| `DB_PASSWORD` | 애플리케이션 DB 비밀번호 | 로컬 환경 파일에서 설정 |
| `JWT_SECRET` | 서비스 JWT 서명 키 | 로컬 환경 파일에서 설정 |

비밀번호와 서명 키를 `application.yml` 또는 Git으로 관리하는 파일에 직접 작성하지 않는다.

## 예정된 실행 절차

### 1. PostgreSQL 실행

```powershell
docker compose up -d
```

### 2. Spring Boot 실행

```powershell
.\gradlew.bat bootRun
```

Spring Boot가 DB에 연결되면 Flyway가 아직 적용되지 않은 마이그레이션만 순서대로 실행한다.

### 3. pgAdmin 4 접속

| 항목 | 값 |
| --- | --- |
| Host | `localhost` |
| Port | `5432` |
| Database | `ai_love_it` |
| Username | `ai_love_it` |
| Password | 로컬 환경 설정 참고 |

### 4. 종료

```powershell
docker compose down
```

일반적인 `docker compose down`은 DB 볼륨을 보존한다. `docker compose down -v`는 로컬 DB 데이터를 삭제하므로 DB 초기화가 필요한 경우에만 사용한다.

## 클라우드 DB 전환

배포 환경에서는 애플리케이션 코드 대신 DB 접속 환경 변수를 변경한다.

```text
로컬: jdbc:postgresql://localhost:5432/ai_love_it
배포: jdbc:postgresql://<cloud-db-host>:5432/ai_love_it
```

인프라 담당자는 PostgreSQL 서버, 데이터베이스, 접속 계정, 네트워크와 비밀 값 주입을 준비한다. Flyway는 준비된 데이터베이스에 애플리케이션 테이블과 제약조건을 생성한다.

로컬 테스트 데이터는 클라우드 DB로 이전하지 않는다. 필요한 기준 데이터와 데모 데이터는 별도의 초기화 방법을 정한다.

## 외부 연동 설정 예정

Storage endpoint/bucket, AI base URL과 서비스 인증, Blockchain Service base URL과 서비스 인증, 요청 timeout·재시도 설정이 필요하다. 정확한 변수명은 구현 시 고정한다. 사용자 지갑 연결이나 개인키는 로그인 실행 요건이 아니다. 공급자 비밀 값은 환경별 Secret 주입으로 관리한다.
