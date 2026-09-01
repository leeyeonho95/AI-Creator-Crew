# 데이터베이스 설계

## 설계 도구와 원본

- ERD 작성 도구는 dbdiagram.io를 사용한다.
- 수정 가능한 원본은 `erd.dbml`로 관리한다.
- 팀 리뷰용 이미지는 `erd.png`로 내보낸다.
- 실제 DB 스키마의 실행 가능한 원본은 Flyway SQL이다.

ERD 설계가 시작되면 이 디렉터리에 다음 파일을 추가한다.

```text
database/
├── README.md
├── erd.dbml
└── erd.png
```

## 설계 원칙

- MySQL 8.x를 사용한다.
- 문자셋은 `utf8mb4`를 사용한다.
- 날짜와 시간은 UTC로 저장한다.
- 테이블과 컬럼 이름은 `snake_case`로 작성한다.
- 기본 PK는 `BIGINT AUTO_INCREMENT`를 사용한다.
- 스키마 변경은 Flyway 마이그레이션으로 관리한다.
- JPA는 `ddl-auto=validate`로 실제 DB와 엔티티의 일치 여부만 확인한다.
- 이미지 원본과 썸네일 바이너리를 DB에 저장하지 않는다.
- 사용자 개인키를 저장하지 않는다.
- 서비스 상태와 온체인 트랜잭션 상태를 구분한다.
- 외부 저장소의 전체 URL보다 환경에 독립적인 객체 키를 저장한다.

## 예상 핵심 도메인

아래 목록은 기획을 바탕으로 한 초안이며 ERD 리뷰 과정에서 변경될 수 있다.

- `User`: 사용자와 서비스 역할
- `CompanyProfile`: 기업 사용자 정보
- `Wallet`: 사용자 지갑 연결 정보
- `Contest`: 콘테스트와 진행 상태
- `ContestRule`: 출품·투표·분배 규칙
- `Submission`: 출품작 메타데이터와 승인 상태
- `SubmissionAsset`: 이미지와 썸네일 객체 정보
- `PairAssignment`: 사용자에게 배정된 비교 쌍
- `Vote`: 커밋·리빌 및 선택 상태
- `BlockchainTransaction`: 트랜잭션 처리 상태
- `BlockchainEvent`: 처리한 온체인 이벤트
- `Reward`: 투표자 보상 상태
- `PrizePayment`: 창작자 상금 상태

## 변경 절차

1. `erd.dbml`을 수정한다.
2. 변경 내용을 팀과 검토한다.
3. `erd.png`를 다시 내보낸다.
4. 새 Flyway 마이그레이션을 작성한다.
5. JPA Entity를 반영한다.
6. 애플리케이션 실행 시 `ddl-auto=validate` 검증을 통과하는지 확인한다.

팀에 공유되어 실행된 기존 Flyway 파일은 수정하지 않는다. 변경이 필요하면 다음 버전의 마이그레이션 파일을 추가한다.

## Flyway 동작 원칙

Flyway는 `flyway_schema_history` 테이블에서 이미 실행한 버전과 체크섬을 관리한다. 애플리케이션이 다시 실행되어도 완료된 마이그레이션은 건너뛰고 새 파일만 실행한다.

예시:

```text
V1__create_users.sql
V2__create_contests.sql
V3__create_submissions.sql
V4__add_wallet_address_to_users.sql
```

Flyway는 MySQL 서버나 클라우드 인스턴스를 생성하지 않는다. 이미 준비된 데이터베이스에 테이블, 인덱스와 제약조건을 생성한다.
