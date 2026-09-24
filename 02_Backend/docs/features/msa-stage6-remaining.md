# MSA 6단계 마무리 — 작업 현황

> 기준: `refactor/BE/msa-structure`(2026-09-24). 이 문서는 6단계를 시작할 때(`0c671a11`) 남아 있던 작업이 어느 커밋으로
> 끝났는지와, 코드 밖에 남은 운영 전환 절차를 적는다. 지시 원문과 체크리스트는
> [최종 작업 지시서](msa-stage6-final-work-order.md), 진행 이력은 [작업 일지](msa-work-log.md), 결정은
> [결정 기록](msa-assumed-decisions.md), 운영 인계는 [인계 문서](msa-infra-handoff.md)가 정본이다.

## 0. 상태를 세 가지로 나눈다

| 구분 | 뜻 | 지금 |
|---|---|---|
| **구현 완료** | 코드·설정·스크립트·문서가 저장소에 있고 테스트가 통과한다 | 아래 1~4 전부 |
| **개발 환경 검증** | 로컬 Docker 스택(가짜 체인)에서 실제로 띄워 확인했다 | 완료(5) |
| **운영 전환** | 운영 비밀값·실데이터·EC2 에서 실행한다 | **실행하지 않았다.** 6 의 절차가 남았다 |

## 1. 결정 (사용자 확정, 결정 #38~#42)

| # | 무엇 | 확정 내용 |
|---|---|---|
| D1 | 6단계 완료 조건 | app 은 화면 조립(관리자·프로필·토큰 내역·리포트)만 맡고, 남의 표를 읽지 않으며, 전용 DB 계정으로 뜬다 |
| D2 | 멘토링 위치 | 별도 Mentoring 서비스. Artwork·Evaluation 데이터는 API 로 받는다. Admin 서비스는 만들지 않는다 |
| D3 | 제재 전파 | 이미 발급된 토큰에도 즉시 적용. 인증 요청마다 Identity 로 확인하고, Identity 를 확인할 수 없으면 503 |
| D4 | 옛 경로 | 프론트가 새 경로로 옮긴다. `/api/auth/local/**`·업무 `/dev/**` 는 local 프로필 전용 |

## 2. 백엔드 (구현 완료)

| # | 작업 | 커밋 |
|---|---|---|
| 5 | app 의 사용자 조회를 `IdentityUsers` 포트로. MSA 스택은 Identity 내부 API | `4658b0c` |
| 6 | 온체인 작품 등록 요청·재확인 worker 를 Artwork 소유로 | `1045860` |
| 7 | MSA 스택 app 은 Identity 이벤트를 자기 `user_profiles` 에만 쓴다 | `4b98327` |
| 8 | Mentoring 서비스 추출(V53, `mentoring` schema, 포트 8086), 멘토 후보·상세는 Evaluation API, 작품은 Artwork API | `3aee40d`, `dc01985` |
| 9 | app 전용 계정 `aicc_app`(`user_profiles`·`identity_event_inbox` DML 만) | `f578fb4` |
| 10 | migration 을 배포 전 단계(`tools/db-migrator`)로. 런타임 DDL 없음(`FLYWAY_ENABLED=false`), Blockchain DB migration 포함, Blockchain 런타임 계정 분리 | `f578fb4` |
| 11 | 한 줄 응답의 `unavailable`, 관리자 자기 제재 금지(`SELF_SANCTION_FORBIDDEN`), 정지 즉시 반영 | `4036437`, `881d898` |
| — | 멘토링 REJECTED·VOIDED 운영 재처리(체인 대조 뒤 미지급만 다시 열기, 감사 기록, 불명확하면 조사 필요) | `9e5423b`, `f5d8e29` |
| — | 가입 보상 PENDING 10분 초과 경고·해소 로그와 점검 API | `810941d` |
| — | local 전용 경로가 다른 프로필에서 404 인지 테스트 | `e6edd3b` |
| — | 로컬 개발 로그인을 identity 모듈로(MSA 스택에서는 identity-service 가 답함). 스택 검증 중 고친 것: local 프로필 evaluation-service 기동, app 의 Artwork 내부 패키지 import, 테스트 힙 | `926a264`, `df75238`, `a38e9d8`, `fbaeb5b` |

## 3. 프론트엔드 (구현 완료, `ebc7040`)

| # | 작업 |
|---|---|
| 12 | `unavailable` 을 "일부를 불러오지 못했습니다"로 표시(토큰 내역, 관리자 회원·대시보드·화풍). 빠진 숫자는 0 이 아니라 `-` |
| 13 | 관리자 보상 청구 화면 `/admin/rewards`(상태별 목록, FAILED 만 「다시 보내기」) |
| 14 | 계정 경로를 `/api/users/me/*` 로 교체 |
| 15 | 토큰 내역 1000줄 한도 안내와 400 처리. `SELF_SANCTION_FORBIDDEN` 안내 |

## 4. 인프라 (구현 완료, `f578fb4`·`8799c8f`)

| # | 작업 |
|---|---|
| 16 | `06_Infra` 에 `STACK_MODE=msa`: `docker-compose.msa.yml`·`docker-compose.msa.<env>.yml`, Gateway 가 backend 의 호스트 포트를 넘겨받는다. 호스트 nginx 가 `/api/auth/local/`·`/internal/` 을 막는다. Gateway 설정은 `LEGACY_APP_UPSTREAM` 템플릿 |
| 17 | 배포 스크립트: migration 단계 → 서비스 순서 교체 → Gateway 재생성, 실패 시 되돌림. `health-check.sh` 가 서비스별 readiness 를 본다 |
| 18 | 계정 스크립트 `scripts/{app,blockchain,identity,artwork,evaluation,studio,mentoring}-db-account.psql` |
| 19 | 멘토링 재처리 절차는 코드(2 의 운영 재처리)로 대신했다. 가입 보상 감시 Jenkins 잡 `Jenkinsfile.signup-reward-watch` |

## 5. 개발 환경 검증

상세는 [작업 일지](msa-work-log.md) 「6단계 최종 검증」. 로컬 Docker 스택·가짜 체인에서 확인한 것이며 운영 환경 검증이 아니다.

- app 을 `aicc_app` 으로 띄워 route_check 94개: gateway = 소유 서비스 직접, 502 0, app·서비스 권한 거절 0
- 정지 0.24초 뒤 기존 토큰이 app·서비스 여섯 곳 모두 401, 복구하면 200. 자기 제재 403
- 서비스를 하나씩 멈추면 해당 칸 `unavailable` 또는 503, 재기동 8~24초 뒤 모두 복구
- 계정 스크립트 재실행으로 어긋난 비밀번호 복구

## 6. 남은 운영 전환 절차 (실행하지 않음)

아래는 **하나도 실행하지 않았다.** 운영 승인과 비밀값이 필요하다. 순서와 명령은 [인계 문서](msa-infra-handoff.md)에 있다.

1. 운영 `/srv/a302/<env>/.env` 에 MSA 비밀값 입력(서비스별 DB 비밀번호, `APP_RUNTIME_DB_PASSWORD`, `BLOCKCHAIN_RUNTIME_DB_PASSWORD`, `DB_OWNER_*`, 내부 키, JWT 키)
2. 배포 전 DB 백업(`06_Infra/scripts/backup.sh`). 전환을 취소하려면 이 백업을 복원해야 한다(옛 backend 는 schema 이동 뒤 뜨지 않는다)
3. 운영 DB 에 이 브랜치의 migration(dev 는 V27 까지 — 적용 전에 `flyway_schema_history` 로 확인, V28~V54)과 계정 스크립트 실행
4. Blockchain 실데이터 이관(`scripts/blockchain-export.psql` → `blockchain-import.psql`)
5. `STACK_MODE=msa` 로 dev 배포 → 확인 → prod 배포(EC2)
6. Jenkins 잡 `signup-reward-watch` 생성
7. 안정화 뒤 public 의 옛 blockchain 표 삭제, 공용 계정의 교차 schema 권한 회수
8. 서비스 6개 추가에 따른 EC2 메모리 확인
