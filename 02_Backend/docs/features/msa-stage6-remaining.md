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

아래는 **하나도 실행하지 않았다.** 운영 승인과 비밀값이 필요하다. dev 에서 끝까지 한 뒤 prod 에 같은 순서를 반복한다.
명령은 dev 기준이다(prod 는 `--env prod`, `/srv/a302/prod`, 브랜치 master). 로컬 스택에서 검증한 것은 migration·계정 단계,
서비스 기동, 경로 대조, 장애 복구까지다. **운영 서버에서 이 순서를 돌려 본 적은 없다.**

### 6.1 먼저 알아야 할 것

- **병합만으로는 MSA 가 되지 않는다.** 병합은 코드를 바꾸고, 어떤 모양으로 뜰지는 서버 `.env` 의 `STACK_MODE` 가 정한다(없으면
  모놀리스). dev 에 푸시되면 Jenkins 가 바로 자동 배포한다(`06_Infra/Jenkinsfile` 트리거).
- **`.env` 준비 없이 병합하면 dev 가 멈춘다.** 이 브랜치의 backend 는 app 안에서 체인을 돌리는 코드를 지웠다(`20e5a7bc`).
  지금 서버 값 `BLOCKCHAIN_ENABLED=true` 를 보면 `BlockchainModeGuard` 가 기동을 멈춘다.
  모놀리스 모드는 기동할 때 Flyway 를 돌리므로, 멈추기 전에 V28~V54(표를 schema 로 옮김)가 먼저 적용될 수도 있다(순서는 확인하지 않았다).
  그러면 자동 롤백한 옛 이미지도 뜨지 않는다.
- **되돌리려면 DB 백업 복원이 필요하다.** 옛 backend(V27 까지)는 schema 이동 뒤 표를 찾지 못한다(`06_Infra/README.md` 「MSA 전환」 6번).
- **Blockchain 이관은 blockchain-service 가 뜨기 전에 끝나야 한다.** `blockchain-import.psql` 은 비어 있는 Blockchain DB 에만 들어간다.
  그런데 `deploy.sh` 는 Blockchain DB migration 직후 서비스까지 띄운다. 그래서 아래 6.3 은 migration 을 손으로 먼저 돌린다.
  → **보완 필요:** `deploy.sh --migrate-only`(migration·계정만 돌리고 멈춤)를 두면 6.3 을 스크립트로 할 수 있다(미구현).

### 6.2 병합 전 준비 (dev 서버)

1. **메모리 확인.** `free -h`. JVM 이 서비스 수만큼 는다. 서비스당 상한은 dev 448M, prod 640M 이고, dev·prod 를 한 EC2 에 올리면 약 7GB 가 더 든다.
2. **dev 푸시 멈춤 공지.** 6.2~6.4 동안 누가 dev 에 푸시하면 준비가 덜 된 상태로 자동 배포된다.
3. **백업.** `bash 06_Infra/scripts/backup.sh --env dev`. 결과 파일 `db-<시각>.sql.gz` 를 따로 보관한다.
4. **Blockchain 표 빼기.** 모놀리스 backend 를 멈춘다(`docker stop` — 체인 쓰기와 worker 가 멈추고 dev 가 잠시 내려간다).
   postgres 컨테이너 안의 빈 임시 폴더에서 `02_Backend/scripts/blockchain-export.psql` 을 공용 DB 에 실행한다.
   나온 CSV 두 개를 `docker cp` 로 꺼내 권한을 막은 폴더에 둔다. 지갑·트랜잭션 데이터라 커밋·공유하지 않는다.
5. **`.env` 작성.** `/srv/a302/dev/.env` 에 `06_Infra/.env.example` 「MSA 스택」 값을 채운다.
   - `STACK_MODE=msa`
   - `AICC_SERVICE_INTERNAL_KEY`
   - `IDENTITY_/ARTWORK_/EVALUATION_/STUDIO_/MENTORING_DB_PASSWORD`, `APP_RUNTIME_DB_PASSWORD`
   - `DB_OWNER_USERNAME`·`DB_OWNER_PASSWORD`(schema 소유자, 지금 공용 계정)
   - `BLOCKCHAIN_DB_OWNER_USERNAME`·`BLOCKCHAIN_DB_OWNER_PASSWORD`, `BLOCKCHAIN_RUNTIME_DB_PASSWORD`

   `validate_env` 가 빈 값과 소유자 비밀번호 재사용을 막는다.

### 6.3 Blockchain DB 를 먼저 만들고 이관 (dev 서버, 손으로)

이 브랜치를 서버 작업 폴더에 checkout 한 상태에서 한다(병합 전이므로 Jenkins 는 아직 이 코드를 모른다).

6. `bash 06_Infra/scripts/build.sh --env dev --tag <태그> --services "db-migrator"` 로 migration 이미지를 만들고,
   `/srv/a302/dev/.tags` 에 `MIGRATOR_TAG=<태그>` 를 적는다(compose 가 이 태그로 이미지를 찾는다).
7. `/srv/a302/dev` 에서 msa compose 파일로 다음을 차례로 실행한다(`deploy.sh` 의 `compose_deploy` 와 같은 파일·env 조합).
   - `up -d --no-deps blockchain-postgres`
   - `--profile migrate run --rm -T blockchain-migrator` (V1~V5)
8. 6.2-4 의 CSV 폴더에서 `blockchain-import.psql` 을 **Blockchain DB 에** 실행한다. 공용 DB 에 실행하면 안 된다.
   행 수를 CSV 와 맞춰 본다.

### 6.4 병합과 배포

9. `refactor/BE/msa-structure` → dev 병합(병합 요청). Jenkins 가 바뀐 서비스를 빌드하고 `deploy.sh` 를 돌린다.
   처음에는 수동 실행에서 `FORCE_ALL` 로 전체를 빌드하는 편이 확실하다. `deploy.sh` 는 다음 순서로 돈다.
   1. app DB migration(V28~V54). 적용 전에 `flyway_schema_history` 가 V27 에서 끝나는지 확인한다.
   2. 계정 스크립트
   3. Blockchain migration(이미 적용돼 있어 건너뜀)과 Blockchain 계정
   4. 서비스 교체: blockchain → identity → artwork → evaluation → studio → mentoring → backend
   5. gateway 재생성

   migration 이 하나라도 실패하면 서비스를 바꾸지 않는다.
10. **확인.**
    - `bash 06_Infra/scripts/health-check.sh --env dev`: 서비스 readiness 와 Gateway `/actuator/health/ready/*`
    - `bash 06_Infra/scripts/signup-reward-check.sh --env dev`: 가입 보상 PENDING 지연 여부
    - 브라우저로 로그인, 투표·보상, 작품 등록, 스튜디오, 멘토링, 관리자(회원·대시보드·보상) 화면을 확인한다.
      dev 는 prod 프로필이라 로컬 로그인이 없다. 그래서 `route_check.py` 는 로그인 없이 도는 경로만 비교된다.
    - 컨테이너 로그에서 `permission denied`·`42501` 이 0 인지 본다.
11. **Jenkins 잡 `signup-reward-watch` 생성**(`06_Infra/jenkins/README.md` §3-3).
12. dev 푸시 멈춤 해제.

### 6.5 prod, 그리고 정리

13. dev 를 충분히 쓴 뒤 prod(master) 에 6.2~6.4 를 반복한다.
14. 안정화 뒤 정리한다. 되돌릴 일이 없다고 판단한 뒤에만 한다.
    - public 의 옛 blockchain 표 삭제
    - schema 소유권을 서비스별 계정으로 옮기기(`ALTER SCHEMA ... OWNER TO`)
    - 공용 계정의 교차 schema 권한 회수
