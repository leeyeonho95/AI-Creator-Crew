# MSA 6단계 최종 작업 지시서 (확정)

> 사용자 확정 2026-09-24. **이 문서가 6단계 마무리의 정본 지시다.** 작업 중 대화가 요약돼도 이 문서를 다시 읽고 체크리스트의
> 다음 항목부터 이어간다. 중간에 정책 선택을 다시 묻지 않는다. 구현 세부는 코드와 테스트에 맞춰 판단한다. 외부 접근 권한이나
> 비밀값이 없어 막히는 작업은 다른 작업을 계속한 뒤 마지막에 정확히 보고한다.
>
> 작업 규칙(변하지 않음): 운영 DB·실제 체인·외부 서비스 접근 금지, dev·master 병합·푸시 금지, force push 금지, 비밀값 커밋 금지,
> 커밋은 gitmoji + 한국어이고 AI 서명 없음, 사용자에게 보이는 글은 한국어, 커밋 단위마다 검증 서브에이전트(작업 지시서 §7),
> 푸시는 작업 브랜치 `refactor/BE/msa-structure` 에만, 푸시 직전 전체 테스트 1회.

## 1. 확정한 설계와 정책

1. **코드 완료 기준:** app 은 관리자·프로필·토큰 내역·리포트 등 화면용 조립 API 만 제공한다. 다른 서비스의 schema 를 직접 읽거나
   쓰지 않고, app 소유 표에만 접근하는 전용 DB 계정으로 실행한다. 도메인 데이터와 쓰기 기능은 소유 서비스에 둔다.
   **코드 완료 / 개발 환경 검증 / 운영 배포 완료는 각각 따로 판정한다.**
2. **Mentoring 은 별도 서비스로 분리한다.** 다음의 주인은 Mentoring 서비스다.
   - `mentoring_threads`·`mentor_settings`
   - 요청·답변
   - 지급·반환과 재처리

   Artwork·Evaluation 정보는 각 서비스 API 로 받는다. 별도 Admin 서비스는 만들지 않는다.
3. **계정 정지는 기존 Access Token 에도 즉시 적용한다.**
   - 인증이 필요한 요청마다 현재 계정 상태를 Identity 의 정본에서 확인하고, 정지·탈퇴 계정은 거절한다.
   - Identity 를 확인할 수 없으면 인증이 필요한 업무 요청을 성공으로 처리하지 않고 503 으로 응답한다.
   - 공개 경로와 서비스 간 내부 인증은 각각의 기존 계약대로 둔다.
   - 정지 API 가 성공한 뒤 기존 토큰으로 요청이 통과하지 않는 것을 검증한다.
4. **옛 경로:**
   - 프론트의 `/api/me/**` 호출을 새 경로로 모두 교체한다.
   - 배포 순서는 백엔드 호환 경로 유지 → 프론트 교체·검증 → 별칭 제거다.
   - `/api/auth/local/**` 와 업무용 `/dev/**` 는 로컬 개발 환경에서만 허용하고 운영에서는 노출하지 않는다. 운영의 정식 기능은
     `/api/**` 를 쓴다.
5. **migration 정본은 별도 migration 실행 단계로 옮긴다.**
   - app 과 각 업무 서비스가 실행 중 DDL 권한으로 migration 을 적용하지 않게 한다.
   - 기존 V1~V52 이력과 적용된 DB 를 보존하고, 새 Mentoring schema migration 까지 순서대로 적용할 수 있게 구성한다.
   - Blockchain 의 별도 DB migration 도 배포 순서에 포함한다.
   - 업무 서비스는 각자 제한된 런타임 계정으로 기동한다.
6. **부분 조회 응답:** 제재 적용·화풍 변경처럼 변경은 성공했지만 함께 보여 주는 통계 조각이 실패한 응답에도 `unavailable` 을
   넣는다. 성공한 값을 임의의 0으로 표시하지 않는다. 기존 응답 필드는 유지하고 프론트에서 부분 조회 실패를 표시한다.
7. **관리자 자기 제재 금지:** 관리자는 자신에게 `NORMAL` 을 포함한 어떤 제재 단계도 적용할 수 없다. 명확한 오류 코드로 응답한다.
8. **토큰 내역 1000건 제한 유지:** 커서 조회는 이번 완료 조건이 아니다. 범위 밖 페이지의 기존 400 을 프론트에서 설명 가능한
   안내로 처리하고, 제한을 API 문서에 적는다.
9. **멘토링 지급·반환 `REJECTED`·`VOIDED` 는 자동 재전송하지 않는다.**
   - 운영자가 DB 기록과 체인 상태를 먼저 대조하고, 미지급이 확인된 경우에만 재처리하는 안전한 운영 경로와 감사 기록을 만든다.
   - 기존 요청 ID 를 무작정 다시 보내거나 수동 SQL 로 상태만 바꾸지 않는다.
   - 지급 여부가 불명확하면 재요청하지 않고 조사 대상으로 남긴다.
10. **가입 보상 `PENDING` 감시:** 10분 이상 쌓인 이벤트를 운영 알림에 연결하고, 복구 후 알림이 해소되는지 확인한다.

## 2. 구현 범위

- **백엔드**
  - app 의 `identity.users` 직접 조회를 Identity API 로 교체한다.
  - 작품 등록 재확인 작업을 Artwork 소유로 옮긴다.
  - MSA 모드에서 app 이 Artwork·Evaluation 읽기 모델에 쓰지 않게 정리한다.
  - Mentoring 서비스를 추출하고 Gateway 의 멘토링 경로를 옮긴다.
  - app 전용 DB 계정과 별도 migration 실행 단계를 만든다.
  - 기존 API 응답·권한·멱등성과 worker 의 단일 실행을 확인한다.
- **프론트엔드**(`01_Frontend`): 계획만 쓰고 남기지 않는다. 실제로 구현한다.
  - 토큰 내역·관리자 회원·대시보드·화풍 화면의 `unavailable` 안내
  - 관리자 보상 상태별 목록과 재전송 버튼
  - 옛 API 호출 교체
  - 토큰 내역 1000건 초과 응답 처리
- **인프라 코드**(`06_Infra`): 인계 문서만 갱신하지 않는다.
  - dev·prod Docker Compose, nginx, Jenkins 빌드·테스트·배포·헬스체크 스크립트를 MSA 와 Mentoring 서비스에 맞게 고친다.
  - 다음 항목이 코드와 문서에서 일치해야 한다: 이미지와 포트, 서비스 간 주소, 환경변수 예시, Gateway 라우팅, readiness,
    migration 실행 순서, 서비스별 DB 계정, worker 스위치, 롤백 방법.
  - dev·prod 의 DB·큐·비밀값 분리를 유지한다.

## 3. 검증과 완료 보고

- **빌드·테스트·기동**
  - 백엔드·프론트 빌드와 관련 테스트
  - Compose 설정 검증
  - 개발 환경 기동
- **app 전용 계정 검증:** app 을 제한된 전용 계정으로 띄워 전체 `route_check` 를 돌리고, 교차 schema 접근과
  `permission denied` 가 0건인지 확인한다.
- **장애·차단 검증**
  - 각 서비스를 하나씩 중단·복구하면서 핵심 화면과 보상·멘토링 경로를 확인한다.
  - 정지 직후 기존 토큰 차단을 검증한다.
- **문서 갱신:** 다음을 최종 코드에 맞게 갱신한다.
  - `msa-stage6-remaining.md`
  - 작업 일지
  - 결정 기록
  - API 문서(`docs/api-specification.md`)
  - `msa-infra-handoff.md`
- **결과 보고**
  - **구현 완료 / 개발 환경 검증 완료 / 운영 전환 미실행 또는 완료** 를 구분해 적는다.
  - 운영 배포에 필요한 코드와 절차의 준비·검증은 이번 범위에 포함한다.
  - 다음 항목은 수행했다고 추정하지 않는다. 실행 여부와 남은 절차를 따로 보고한다: 운영 비밀값 입력, 실데이터 이관, 옛 표
    삭제, 권한 회수, 실제 EC2 운영 배포.

## 4. 진행 체크리스트

상태: ☐ 안 함 · ◐ 진행 중 · ☑ 완료(커밋 해시). 한 항목이 끝날 때마다 이 표를 갱신하고 같은 커밋에 넣는다.

### 백엔드

| # | 항목 | 정책 | 상태 |
|---|---|---|---|
| B1 | 관리자 자기 제재 금지(`SELF_SANCTION_FORBIDDEN` 403, Identity 정책 + app 사전 확인 + 원격 코드 전달) | 7 | ☑ `4036437` |
| B2 | 한 줄 응답 `unavailable`, 빠진 조각 값은 0 대신 null(회원·화풍·대시보드 today·queue 포함) | 6 | ☑ `4036437` |
| B3 | 계정 상태 즉시 적용 — 인증 요청마다 Identity 정본 확인, 확인 불가 503, 정지 직후 기존 토큰 차단 검증 | 3 | ☑ `881d898` (결정 #38) |
| B4 | app 의 `CurrentUserQueryService` 직접 조회 → Identity API | 1 | ☑ `4658b0c` (`IdentityUsers` 포트. 멘토링 사용처는 B7 에서 서비스로 옮긴다) |
| B5 | 작품 등록 재확인 worker → Artwork 소유 | 1 | ☑ `1045860` (`artwork.registration`, 지갑은 `creator_profiles`) |
| B6 | MSA 모드 app 이 Artwork·Evaluation 읽기 모델에 쓰지 않음 | 1 | ☑ `4b98327` (`IDENTITY_EVENTS_LOCAL_READ_MODELS_ENABLED=false`) |
| B7 | Mentoring 서비스 추출(`mentoring` schema, 모듈·`services/mentoring-service`, Artwork·Evaluation API 사용, 지급·반환 worker 단일 실행, Gateway 경로 이동) | 2 | ☑ `3aee40d` (결정 #39·V53) |
| B8 | 멘토링 REJECTED·VOIDED 운영 재처리(체인 대조 먼저, 미지급 확인 시만, 감사 기록, 불명확하면 조사 대상) | 9 | ☑ `9e5423b` (결정 #40·V54) |
| B9 | 가입 보상 PENDING 10분 감시 → 운영 알림, 복구 후 해소 확인 | 10 | ☑ `810941d` (결정 #41. 인프라 Job 기동은 V3) |
| B10 | 별도 migration 실행 단계(런타임 DDL 금지, V1~V52 보존, Mentoring migration, Blockchain DB migration 순서) | 5 | ☑ (이 커밋, 결정 #42 `tools/db-migrator`) |
| B11 | app 전용 DB 계정(app 소유 표만) + 업무 서비스 제한 런타임 계정 | 1·5 | ☑ (이 커밋, `aicc_app`·`aicc_blockchain_runtime`. 실제 기동 확인은 V2) |
| B12 | `/api/auth/local/**`·업무용 `/dev/**` 운영 비노출(로컬 프로필만) | 4 | ☑ `e6edd3b` (모두 `@Profile("local")` 확인·`LocalOnlyRoutesTests`. 운영 nginx 차단은 I2) |
| B13 | 토큰 내역 1000건 제한 API 문서 명시 | 8 | ☑ `4036437` (API 문서 §2.1·§2.11) |

### 프론트엔드(`01_Frontend`)

| # | 항목 | 정책 | 상태 |
|---|---|---|---|
| F1 | `/api/me/**` 호출 4곳 → `/api/users/me/**`(MSW 핸들러 포함) | 4 | ☑ (이 커밋) |
| F2 | 토큰 내역·관리자 회원·대시보드·화풍의 `unavailable` 안내, null 값 표시 | 6 | ☑ (이 커밋, `PartialNotice`·`orDash`) |
| F3 | 관리자 보상 상태별 목록·재전송 버튼(새 관리자 메뉴) | — | ☑ (이 커밋, `/admin/rewards`) |
| F4 | 토큰 내역 1000건 초과 400 안내 | 8 | ☑ (이 커밋, 쪽 번호도 1000건까지) |
| F5 | 자기 제재 오류 코드 안내 | 7 | ☑ (이 커밋, `SELF_SANCTION_FORBIDDEN`) |
| F6 | lint·typecheck·test·build 통과 | — | ☑ (이 커밋, verify 617건·build) |

### 인프라 코드(`06_Infra`)

| # | 항목 | 상태 |
|---|---|---|
| I1 | dev·prod Compose 에 Gateway·서비스 6개(Mentoring 포함)·migration 실행 단계·서비스별 계정 환경변수 | ☑ (이 커밋, `docker-compose.msa*.yml`, `STACK_MODE=msa`) |
| I2 | 호스트 nginx(`nginx/conf.d/app.conf`)를 Gateway 로 연결, readiness 경로 | ☑ (이 커밋, gateway 가 backend 포트를 이어받음·로컬 로그인·/internal 가장자리 차단) |
| I3 | Jenkins·scripts(build·test·deploy·health-check·changed-services·check-contracts·lib)를 서비스별 이미지에 맞춤, migration 단계 순서, 롤백 | ☑ (이 커밋) |
| I4 | `.env.example`·README 를 코드와 일치(포트·주소·스위치·계정·롤백) | ☑ (이 커밋, README 「MSA 전환」) |
| I5 | `docker compose config` 로 dev·prod 설정 검증 | ☑ (dev·prod × monolith·msa 네 조합, Gateway 템플릿·호스트 nginx `nginx -t`) |

### 검증·문서·보고

| # | 항목 | 상태 |
|---|---|---|
| V1 | 백엔드 전체 테스트, 프론트 verify·build | ☑ 백엔드 887건·`verifyServiceBoundaries`(`a38e9d8`), 프론트 verify 617건·build(`ebc7040`) |
| V2 | 로컬 스택 기동, app 전용 계정으로 route_check 전체 — 교차 schema·permission denied 0건 | ☑ 94개, 502 0, app·서비스 권한 거절 0(작업 일지 「6단계 최종 검증」) |
| V3 | 서비스 하나씩 중단·복구(핵심 화면, 보상, 멘토링), 정지 직후 기존 토큰 차단 | ☑ 6개 서비스 중단·복구, 정지 0.24초 뒤 401 |
| V4 | 문서 5종 갱신(`msa-stage6-remaining`, 작업 일지, 결정 기록, API 문서, 인계 문서) | ☑ |
| V5 | 최종 보고: 구현 완료 / 개발 환경 검증 완료 / 운영 전환 미실행 구분, 실행하지 않은 운영 항목과 남은 절차 | ☑ 채팅 보고. 남은 절차는 [작업 현황](msa-stage6-remaining.md) §6 |
