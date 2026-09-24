# MSA 6단계 마무리 — 남은 작업 전체

> 기준: `refactor/BE/msa-structure` `0c671a11`(2026-09-24). 진행 이력은 [작업 일지](msa-work-log.md), 결정은
> [결정 기록](msa-assumed-decisions.md), 운영 인계는 [인계 문서](msa-infra-handoff.md), 조립 계약은
> [조립 API](msa-composition-api.md)가 정본이다.

## 0. 지금까지 끝난 것

- 1~5단계 완료(마일스톤 통과). Identity·Artwork·Evaluation·Studio·Blockchain 서비스가 전용 DB 계정으로 뜬다.
- 6단계에서 사용자 결정 #33~#37을 반영했다.
  - 보상 청구 상태와 운영 재처리
  - 검수 → Artwork
  - 제재 정책 → Identity
  - 열람권·출처 → Artwork
  - 서버 측 조립: 토큰 내역·관리자 회원·대시보드·화풍 지표·내 프로필·공개 프로필·작품 리포트·내 설정 멘토 자격
- 장애 수정도 끝냈다.
  - 이벤트 404 재시도
  - MinIO 오류 구분과 등록 트랜잭션 밖 읽기
  - 제재 정지 원인 기록(V52)
  - Gateway readiness
- 전체 테스트 861건 통과.

## 1. 먼저 정해야 할 것 (사람의 결정)

| # | 무엇 | 선택지 | 막는 작업 |
|---|---|---|---|
| D1 | **6단계 완료 조건 재정의** | 설계의 조건은 "app 의 모든 경로를 새 서비스로 이동"이다. 그런데 "새 Admin 서비스는 만들지 않는다"로 app 이 조립 역할(관리자·프로필·토큰 내역·리포트)을 맡게 됐다. 조건을 **"app 은 조립·멘토링만 맡고, 남의 표를 읽지 않으며, 전용 DB 계정으로 뜬다"** 로 바꿀지 정한다 | 9·10·20 |
| D2 | **멘토링 위치** | (가) 별도 Mentoring 서비스로 뺀다 — 서비스·배포 대상이 하나 는다 / (나) app 에 두고 다른 서비스 데이터는 조각 API 로 받는다 — 프로필·리포트와 같은 방식 | 8·9 |
| D3 | **제재 전파 지연 허용** | 정지된 사용자가 Access Token 만료 전까지 최대 15분 통과되는 것을 받아들일지, 토큰 폐기 목록 등으로 줄일지 | — |
| D4 | **옛 경로 정리 시점** | `/api/me/**` 별칭, `/api/auth/local/**`, `/dev/**` 를 언제 지울지. 프론트 배포에 맞춰야 한다 | 14 |

## 2. 백엔드 코드 작업

### 결정 없이 바로 할 수 있는 것

| # | 작업 | 지금 상태 | 완료 기준 |
|---|---|---|---|
| 5 | **app 의 사용자 조회를 Identity 내부 API 로** | `CurrentUserQueryService` 로 `identity.users` 를 같은 프로세스에서 읽는다. 쓰는 곳: 내 프로필, 내 설정, 토큰 내역, 공개 프로필, 멘토링 요청, Studio 지갑 조회(`LocalStudioWalletLookup`), 작품 등록 요청(`WorkRegistrationRequestTransaction`) | MSA 모드에서 app 이 `identity.*` 를 읽지 않는다. `GET /internal/v1/users/{id}` 등 Identity API 로 받는다 |
| 6 | **작품 등록 재확인 worker 이동** | `RemoteWorkRegistrationCandidateRepository` 가 `artworks` 를 직접 읽는다 | artwork-service 로 옮기거나 Artwork 조각 API 로 후보를 받는다 |
| 7 | **app 이 남의 읽기 모델에 쓰는 것 제거** | app 이 Identity 이벤트를 받아 `artwork.creator_profiles`·`evaluation.member_profiles` 에도 쓴다(마일스톤 ⚪). 각 서비스가 이미 직접 받는다 | MSA 모드 app 은 `user_profiles`(자기 것)에만 쓴다 |
| 11 | **남은 소소한 항목** | 한 줄 응답(제재 적용·화풍 켜고 끄기)에 `unavailable` 칸 없음, 관리자 자기 제재 가능, 가입 보상 PENDING 감시 알림 없음 | 각각 넣을지 정하고 반영한다. 감시 쿼리는 인계 문서에 있다 |

### 결정이 난 뒤 하는 것

| # | 작업 | 필요한 결정 | 완료 기준 |
|---|---|---|---|
| 8 | **멘토링** | D2 | 멘토 찾기(`JdbcMentorQuery`)가 artwork·evaluation 표를 읽지 않는다. (가)면 Mentoring 서비스 추출·Gateway 경로 이동, (나)면 조각 API 조립 |
| 9 | **app 전용 DB 계정** | D1·D2, 5~8 완료 | `aicc_app` 계정은 public 의 app 소유 표(`user_profiles`, 멘토링 표 등)만 권한을 갖고, app 이 이 계정으로 뜬다 |
| 10 | **migration 정본 이동** | D1 | 지금은 app 이 V1~V52 를 모두 적용하고 서비스들은 Flyway 가 없다(`ddl-auto: validate`). 서비스별 schema migration 을 누가 적용할지 정하고 옮긴다 — 각 서비스 Flyway 또는 별도 migration 작업. 교차 권한 회수의 전제다 |

## 3. 프론트엔드

| # | 작업 | 근거 |
|---|---|---|
| 12 | 조각 장애 때 응답에 오는 `unavailable` 을 화면에 표시한다("일부를 불러오지 못했습니다") — 토큰 내역, 관리자 회원·대시보드·화풍 | 결정 #37 |
| 13 | 관리자 보상 재처리 화면(상태별 목록, 재전송 버튼). API 는 있다: `GET /api/admin/rewards?kind&status`, `POST /api/admin/rewards/{kind}/{claimId}/retry` | 결정 #33 |
| 14 | D4 에 맞춰 옛 별칭 경로를 교체한다 | D4 |
| 15 | 토큰 내역이 최근 1000줄을 넘는 쪽에서 400 이 오는 것을 처리한다. 더 필요하면 커서 방식은 백엔드 후속이다 | 결정 #37 §2.3 |

## 4. 인프라·운영 전환 (작업 지시서상 범위 밖, Infra 담당)

| # | 작업 | 참고 |
|---|---|---|
| 16 | `infra/nginx/msa.conf` 를 운영 nginx(`06_Infra/nginx/conf.d/app.conf`)에 반영한다. `/actuator/health/ready/<서비스>` 를 모니터링에 연결한다(`/actuator/health` 는 nginx 생존만 뜻한다) | 인계 문서 §3·§4 |
| 17 | 서비스 전용 DB 계정 스크립트(`scripts/*-db-account.psql`)를 운영에 적용한다(V48~V52 뒤 다시 실행). 새 환경변수(`COMPOSITION_*`, `ARTWORK_/EVALUATION_/STUDIO_SERVICE_BASE_URL` 등)를 넣는다 | 인계 문서 §3 |
| 18 | 실데이터 이관, public 의 옛 blockchain 표 삭제, 공용 계정 권한 회수, ES256 키 배포, CI/CD 편입 | 작업 일지 "막힘·보류" |
| 19 | 멘토링 지급·반환이 REJECTED·VOIDED 로 끝났을 때 수동으로 다시 요청하는 운영 절차를 정한다 | 작업 일지 "막힘·보류" |

## 5. 마무리 검증

| # | 작업 | 완료 기준 |
|---|---|---|
| 20 | **최종 마일스톤** | app 을 전용 계정(9)으로 띄우고 `scripts/msa-verify/route_check.py` 전체 경로를 돌려 permission denied 0건, 교차 schema 접근 0건을 확인한다. 서비스를 하나씩 멈추는 장애 시나리오를 다시 돌리고, `scripts/msa-verify/gateway_ready.sh` 가 모두 200 인지 본다. 작업 일지·결정 기록·인계 문서를 최종 갱신한다 |

## 6. 순서 요약

1. **D1~D4 결정** (사람)
2. **5·6·7·11** (백엔드, 바로 가능) — 프론트 12·13·15 와 인프라 16·17 은 나란히 진행해도 된다
3. **8** (D2 뒤) → **9·10** (D1 뒤, 5~8 완료 후) → **14** (D4 뒤)
4. **18·19** (Infra, 운영 승인 필요)
5. **20** 최종 확인
