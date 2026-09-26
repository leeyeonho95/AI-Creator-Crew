# MSA 전환 작업 일지

세션이 바뀌어도 이 파일만 읽고 이어갈 수 있게 적는다. 결정은 [`msa-assumed-decisions.md`](msa-assumed-decisions.md), 설계는 [`msa-migration-design.md`](msa-migration-design.md) §9.

## 현재 위치
- 진행 방식: **단계마다 멈추지 않고 6단계까지 계속한다** (2026-09-23 사용자 지시. 작업 지시서 §1 도 고쳤다)
- 상태: 1~6단계 **구현 완료**(2026-09-24). 6단계 확정 정책 10개와 체크리스트는 [최종 작업 지시서](msa-stage6-final-work-order.md),
  항목별 커밋은 [작업 현황](msa-stage6-remaining.md). 로컬 Docker 스택(가짜 체인)에서 **개발 환경 검증**을 마쳤다(아래 「6단계 최종 검증」).
  **운영 전환은 실행하지 않았다** — 운영 비밀값 입력, 실데이터 이관, 옛 표 삭제, 권한 회수, EC2 배포, Jenkins 잡 생성이 남았다
- 마지막 커밋: `git log -1`. 작업 브랜치에 푸시함
- 다음 할 일: 운영 전환(Infra·운영 승인). 절차는 [인계 문서](msa-infra-handoff.md)와 `06_Infra/README.md` 「MSA 전환」
- MSA 스택에서 호스트 app 은 `AI_ANALYSIS_WORKER_ENABLED=false AI_VOCABULARY_SYNC_ENABLED=false ARTWORK_INTERNAL_API_ENABLED=false ARTWORK_OUTBOX_RELAY_ENABLED=false REWARD_DISPATCH_ENABLED=false STUDIO_RESULT_LISTENER_ENABLED=false STUDIO_REAPER_ENABLED=false STUDIO_RESULT_RETRY_ENABLED=false FLYWAY_ENABLED=false SPRING_JPA_HIBERNATE_DDL_AUTO=none DB_USERNAME=aicc_app WORK_REGISTRATION_ENABLED=false MENTORING_RELEASE_ENABLED=false MENTORING_REFUND_ENABLED=false IDENTITY_REMOTE_ENABLED=true IDENTITY_EVENTS_LOCAL_READ_MODELS_ENABLED=false IDENTITY_SANCTIONS_REMOTE_ENABLED=true IDENTITY_SERVICE_BASE_URL=http://localhost:8081 IDENTITY_PREFERENCES_REMOTE_ENABLED=true BLOCKCHAIN_REMOTE_ENABLED=true COMPOSITION_REMOTE_ENABLED=true`(+ `ARTWORK_SERVICE_BASE_URL`·`EVALUATION_SERVICE_BASE_URL`·`STUDIO_SERVICE_BASE_URL`·`MENTORING_SERVICE_BASE_URL`) 로 띄운다(체인 연동까지 볼 때는 `WORK_CONFIRMATION_RECEIVER_ENABLED=true`, [인계 문서](msa-infra-handoff.md) §3)
- 서비스·app 은 전용 DB 계정으로 뜬다(결정 #31·#42). 로컬 `infra/compose.msa.yml` 의 `app-migrator`·`db-accounts`·`blockchain-migrator`·`blockchain-db-account` 가 migration 과 계정(`scripts/*-db-account.psql`)을 먼저 끝낸다
- 운영 인계: [`msa-infra-handoff.md`](msa-infra-handoff.md)
- 6단계 마무리에 남은 작업 전체: [`msa-stage6-remaining.md`](msa-stage6-remaining.md)

## 완료
| 날짜 | 단계 | 커밋 | 검증 결과 |
|---|---|---|---|
| 2026-09-23 | 0 dev 병합 | `6163df7` (이전 세션) | 마이그레이션 app V1~V30·blockchain-service V1~V5 중복 없음 |
| 2026-09-23 | 0 병합 보정 | `f68bae5` 프롬프트 열람권 확인을 blockchain-service 원격 호출로 | 🔴 1건(트랜잭션 안 원격 대기) → `285ceea` 로 해소, 재검증 진행 가능 |
| 2026-09-23 | 0 테스트 복구 | `f27deb5` 깨진 테스트를 원격 계약 기준으로 | 컴파일 복구, 관련 50개 통과 |
| 2026-09-23 | 0 병합 결함 | `596ee60` 토큰 내역 500 수정 | `MyWalletApiTests` 18/18 |
| 2026-09-23 | 0 병합 결함 | `285ceea` 열람권 확인 트랜잭션 제거 + 문서 정정 | 회귀 테스트가 변이(`@Transactional` 복원)를 잡는 것까지 실행 확인 |
| 2026-09-23 | 0 스택 점검 | (코드 변경 없음) | 이슈 5번: gateway 경유 89/89 = 직접 응답, 502 0. 이슈 6번: blockchain-service 중단→복구 뒤 outbox DELIVERED, 요청 1건 |
| 2026-09-23 | 0 마일스톤 검증 | `2d6acba..90b536d` | **진행 가능.** 검증 에이전트가 새 DB·새 지갑으로 독립 재현: 컨테이너 7개 healthy, 89/89 상태·본문·`Location` 일치, `/internal` 변형 10여 종 nginx 404, outbox 재시도 10→20→40초 뒤 DELIVERED·요청 1건, 강제 재전달에도 1건(소비 쪽 멱등). 🟡 3·⚪ 2 (아래) |
| 2026-09-23 | 1 ① 가입 보상 outbox 단일화 | `4014813` | 진행 가능 |
| 2026-09-23 | 1 ② 투표·게임 보상 재전송(이슈 3) | `dc2818c` | 진행 가능 |
| 2026-09-23 | 1 ③ 멘토링 체인 실패 종결(이슈 11) | `7d186b8` | 진행 가능 |
| 2026-09-23 | 1 ④ app 의 Blockchain 표 SQL 제거 | `fc77bf9` | 진행 가능 |
| 2026-09-23 | 1 ⑤ 테스트 보강 | `391a410` | 진행 가능 (변이 2개 잡음) |
| 2026-09-23 | 1 ⑥ 이관 스크립트 로컬 검증 | `d53fd13` | 진행 가능 (독립 재현 일치) |
| 2026-09-23 | 1 ⑦ 원격 모드 스택 검증 | `a86be38` | 가짜 체인으로 가입·투표 보상, 작품 등록(→확정 outbox→app 수신부→`onchain_work_id`), 멘토링 지급(→지급 해시) 모두 CONFIRMED. 토큰 내역에 해시·잔액. blockchain-service 중단 중 투표 완료 200 `REWARD_STATUS_UNKNOWN` → 복구 19초 뒤 재전송 CONFIRMED. compose 에 멘토링 제출 스위치가 빠져 있던 것을 찾아 고침 |
| 2026-09-23 | 1 마일스톤 | `4014813..fe6a0d3` | 진행 가능. 이슈 3·11·6 잔여분 해결 확인, 원격 모드 4흐름 CONFIRMED, 장애 중 투표 완료 200 → 복구 뒤 재전송 |
| 2026-09-23 | 2a ① Identity 내부 API·이벤트 | `9322dc4` | 진행 가능. 🟡 4건 중 3건은 2b ① 에서 해결(낙관적 잠금 충돌, outbox 색인, 문서) |
| 2026-09-23 | 2a ② identity-service 설정·로케일 | `a9ea1b1` | 진행 가능 |
| 2026-09-23 | 2a 마일스톤 | `9322dc4..b55a61c` | 진행 가능. 내부 API 변형 42종, 이벤트, SSAFY 302, 로케일, 경로 89/89 |
| 2026-09-23 | 2b ① 사용자 읽기 모델·프로필 이벤트 | `ed62f16`, `6d088c3` | 진행 가능. 사진·JPA 동시 변경 20회×2 실패 0, 뒤섞은 84회 전달에도 읽기 모델 = `users`, 수신부 경로 변형 모두 401·403 |
| 2026-09-23 | 2b ② 읽기 모델 JOIN·멘토 설정 | `5a83284` | **🔴 2건** — ⓐ app 단독(운영 모양)에서 새 가입자가 `user_profiles` 에 안 들어가 관리자 목록·작품·대화에서 빠지고 제재 404 ⓑ Identity 어댑터가 Mentoring 소유 `mentor_settings` 를 SQL 로 직접 읽고 씀 → 아래 수정 커밋 |
| 2026-09-23 | 2b ② 🔴 수정 | `6e47ba2` | 재검증 **진행 가능** — 변이 2종(반영 끔·행 안 닫음)을 새 테스트가 모두 잡음, relay 켠 실행에서 로컬 반영 뒤 HTTP 재전달 `applied:false`·결과 동일. 🟡 문서 조립 표·거절 시 무로그 → 다음 커밋에서 정정 | ⓐ `LocalProfileEventSink` 로 같은 트랜잭션 반영, relay 꺼짐이면 outbox DELIVERED ⓑ `MentorSettingsStore` 포트. 트리거 없이 도는 `UserProfileLocalProjectionTests` 2건 추가. 🟡 수신부 길이 검사·키 먼저 확인·옛 버전 `applied:false`·프로필 relay 설정 검사도 반영. 설정 화면 멘토 자격 20경기 → `RANK_ELIGIBLE_FROM`(10)으로 멘토 찾기와 맞춤 |
| 2026-09-23 | 2b ③ Identity schema·FK 끊기 | `a4bb53e` | 마일스톤에서 함께 검증 |
| 2026-09-23 | 2b 마일스톤 | `b55a61c..8b66771` | **진행 가능.** Identity 밖 `users`·`auth_identities`·`identity_outbox` SQL·Repository import 0. gateway 로 바꾼 닉네임이 약 10초 뒤 갤러리·상세·랭킹·멘토 목록에 반영, app 중단 중 변경은 재시작 뒤 5번째 시도에 DELIVERED. `aicc_identity` 전용 계정은 public 표 조회·표 생성·DELETE 가 모두 거절되고 그 계정으로 가입·로그인·내부 API 42건 정상. 경로 89/89, 가입·투표 보상 CONFIRMED. 🟠 app 단독에서 새 사용자 행 부재(= 2b② 🔴 ⓐ, 수정 커밋에서 해결), 🟡 Identity 문서 옛 문장·⚪ yml 주석 → 정정 |
| 2026-09-23 | 2b 전체 테스트 | `93ce0ed` | 716건 통과 (app 543, evaluation 123, blockchain 18, identity 18, artwork 8, blockchain-service 6), `verifyServiceBoundaries` 통과 → 작업 브랜치 푸시 |
| 2026-09-23 | 3a ① 작품 이벤트 | `cfe9db2` | 관련 테스트 7건(공개 전 무음, 공개 스냅샷, 한 트랜잭션 한 건, JPA 경로, 프롬프트·해시태그, 철회·삭제, 동시 변경 번호) |
| 2026-09-23 | 3a ② 작품 내부 API | `91d7937` | 관련 테스트: 내부 API 5건, Studio 12개 클래스, `modules:artwork` |
| 2026-09-23 | 3a 검증 | `93ce0ed..91d7937` | **진행 가능.** 업무 흐름 8종이 트랜잭션당 이벤트 한 건, 시간대 4종 거짓 변경 0, 비공개·판매 프롬프트 유출 없음, 내부 API 경로 변형 우회 없음(실제 Tomcat). 🟠 태그 트리거 과잉 계산·반대 순서 교착 → V40(`d9157ab`)에서 수정. 🟡 대량 변경 비용, 커밋되는 흐름 테스트 부족, 결정 #14 서술 보완(반영) |
| 2026-09-23 | 3b ① artwork schema·창작자 읽기 모델 | `b3e14d9` | 관련 61건 + migration 검사, 전체 729건 통과 |
| 2026-09-23 | 3b ② 프로필 이벤트 수신처별 전달 | `ca9a53c` | 관련 34건(두 수신처 전달·한쪽 장애 재시도·영구 거절 FAILED) |
| 2026-09-23 | 3a 후속 V40 트리거 잠금 순서 | `d9157ab` | 반대 순서 트랜잭션 16건 교착 0, 화풍 이름 변경 무음 |
| 2026-09-23 | 3b ③ Rating·열람권 원격 포트 | `c2e1ff7` | 실제 app 을 띄운 왕복 비교 5건(원격 = 로컬, 장애 시 화면별 물러섬) |
| 2026-09-23 | 3b ④ artwork-service 실행 | `aa8421f` | artwork-service 단독 기동 테스트 5건(갤러리·상세·쿠키 인증·경로 거절·창작자 이벤트·내부 요약) |
| 2026-09-24 | 3c Artwork 밖 직접 쓰기 정리 | `f62083a` | 관련 109건(Studio 12개 클래스·분류·출처·등록·경계 검사). `StudioCreationsApiTests.ordersNewestFirst` 가 자정 직후(00:00:01)에 한 번 실패 — 테스트 스스로 적어 둔 날짜 경계 간헐 실패이고 재실행 통과, 이번 변경과 무관 |
| 2026-09-24 | 3b ①②·V40 검증 | `91d7937..d9157ab` | **🔴 1건** — identity-service 분리 구성에서 app 수신부가 `user_profiles` 만 채워 `creator_profiles` 가 멈춤(검증 시점엔 artwork-service 수신부 전) → 아래 수정. 🟠 V40 트리거 이름순 실행으로 즉시 모드에서 이벤트 누락 → V41, 🟠 outbox 닫기가 이력 전체 집계 → 열린 행 기준. 🟡 결정 #14·#16·#17 서술(정정), V40 대량 변경 비용 서술(V41 머리말에 정정). 확인됨: V38 이 실데이터 DB 에 적용·시퀀스 유지, 이름 중복 없음, 수신부 경로 변형 11종 거절, 동시 worker 중복 전달 0, V39 이전 PENDING 행 전달, 임시 표 누수 없음, 반대 순서 교착 V37 6/6 → V40 0/6 |
| 2026-09-24 | 3b 검증 🔴·🟠 수정 | (이 커밋) | app 수신부가 모든 로컬 읽기 모델에 한 트랜잭션으로 반영, V41 트리거 순서, 닫기 쿼리, `scripts/creator-profiles-resync.sql`. 관련 29건 |
| 2026-09-24 | 3c·수정 검증 | `c8fbeaa..f185728` | **진행 가능.** 옮긴 로직 한 줄씩 같음, 수신부 한쪽 실패 시 둘 다 롤백, V41 제거 변이를 테스트가 잡음, 닫기 쿼리 225ms → 0.21ms, 재동기화 멱등. 🟠 경계 검사가 static import·전체 이름을 놓침 → `ea1bd2f` 에서 정규식으로 |
| 2026-09-24 | 3a·3b 마일스톤 | `93ce0ed..c8fbeaa` | **🔴 2건** — artwork-service 가 읽기 전용 트랜잭션 안에서 Evaluation 원격을 기다려 커넥션 풀이 마름(4초 지연 재현), 원격 4xx 를 503 으로 바꿔 잘못된 cursor 응답이 400 → 503 → 아래 수정. 통과: 업로드→가짜 ML→allow/review/block, 어휘 동기화, `aicc_artwork` SQL 1,783건 모두 artwork schema·권한 거절 0, 이벤트 트랜잭션당 1건, 창작자 두 수신처·장애 뒤 재전송, Rating·열람권 27개 경로 옛 app 과 같음, route_check 90/90·artwork 14개 상태 차이 0, 내부 API 441건 우회 0, 가짜 체인 회귀 4흐름 CONFIRMED. 🟠 관리자 검수 승인이 app 에서 Artwork 서비스를 부름(결정 #20 에 적음), 🟡 compose ML 키·일지 해시·#18 서술(정정), ⚪ seed 마지막 SELECT 순서(정정)·gateway 대문자 `/INTERNAL`(서비스가 401·403) |
| 2026-09-24 | 3b 마일스톤 🔴 수정 | `3ce9f32` | 원격 호출 서비스의 클래스 트랜잭션 제거 + 트랜잭션 없음 회귀 테스트, 원격 4xx 그대로 전달 + 왕복 테스트 |
| 2026-09-24 | 3b 수정 검증 | `533f1b3..3ce9f32` | **진행 가능.** 4초 지연 원격에 동시 15건: 수정 전 `idle in transaction` 4·500 5건 → 수정 후 모두 200·`idle` 만. 새 테스트 둘 다 수정 전 코드에서 실패. 🟠 모든 4xx 를 넘기면 계약 어긋남(404)이 묻힘 → `4b3580c` 에서 허용 목록 |
| 2026-09-24 | 3단계 전체 테스트·푸시 | `5f217a3` | 754건 통과(app 576, evaluation 123, blockchain 18, identity 18, artwork 8, artwork-service 5, blockchain-service 6). 4단계 ③ 까지 함께 푸시 |
| 2026-09-24 | 4 ① evaluation schema | `42f7432` | 평가 관련 175건 |
| 2026-09-24 | 4 ② 작품 이벤트 relay·읽기 모델 | `ea1bd2f`, `533f1b3` | relay 같은 프로세스·HTTP 5건, 평가 관련 163건(철회 픽스처 하나는 실제 경로 ACTIVE→WITHDRAWN 으로) |
| 2026-09-24 | 4 ③ 모듈 이동·보상/제재 클라이언트 | `5f217a3` | 164건, 모듈 `-parameters` 빠짐(이름 없는 인자 500)을 테스트가 잡아 고침 |
| 2026-09-24 | 4 ④ Rating 조회 읽기 모델·evaluation-service | `e400105`, (이 커밋) | Rating 조회 기대값 테스트 3건, evaluation-service 단독 기동 5건, artwork-service 5건, 왕복 6건 |
| 2026-09-24 | 4단계 앞 커밋 검증 | `f185728..e400105` | **🔴 1건** — 내 작품 목록(`/api/users/me/works`)을 비동기 읽기 모델로 만들어 숨김·제목 변경이 1.3~3초 늦게 보임 → `930c8c1` 에서 목록은 Artwork 표로, 숫자만 Evaluation 에 번호별로(`standings:batch-get`). 🟡 relay 가 보상 재전송과 스케줄 스레드 하나를 나눠 씀(→ 스레드 4개), 숨긴 작품이 랭킹에 약 2초 남음(결정 #25 에 적음), 대조 스크립트가 철회 작품도 비교(→ 공개만), `tags.code` 변경은 이벤트 없음(코드 경로 없음), Evaluation 수신부 전용 테스트 없음(evaluation-service 기동 테스트가 일부 덮음). 확인됨: 실데이터 V42·V43 적용, API 836건 옛 app 과 같음, relay 1249건 중복·교착 0, 수신부 경로 변형 11종 거절, 보상 판정 12명 같음 |
| 2026-09-24 | 4단계 🔴 수정 | `930c8c1` | 관련 31건 + 숨김·제목을 읽기 모델 없이 바꿔도 목록이 곧바로 따라오는 테스트 |
| 2026-09-24 | 5 ① studio schema | `d8cd522` | Studio·지갑·migration 132건 |
| 2026-09-24 | 5 ② RESULT_RECEIVED·재시도·멱등 키 | `4fad7d4` | 123건(결과 수신 뒤 등록 실패 → 재시도 → 성공, 한도 뒤 실패로 닫기, 리퍼가 안 내림, 재배달, 두 worker 동시 집기, 객체 키 재호출은 객체를 다시 안 읽음, 남의 키 409) |
| 2026-09-24 | 5 ③ Studio 모듈 이동·포트 | `c899ad8` | Studio·코칭·토큰·분류·경계 167건 |
| 2026-09-24 | 5 ④ studio-service | `aafdda0` | studio-service 단독 기동 2건(실제 RabbitMQ·Postgres, 가짜 Artwork·Identity·Blockchain), Studio 소유 경계 검사, artwork-service 5건 |
| 2026-09-24 | 5단계 커밋 검증 | `72b4c37..aafdda0` | **진행 가능.** 🟡 화면 폴링(2분)보다 긴 등록 재시도, MinIO 일시 실패가 영구 실패(STORAGE_MISSING)로, 재시도 worker 한 번 20건이 임대보다 길 수 있음, 작업 일지 → 결정 #27 보완·worker 5건으로(`652e571`). 확인: 경계(남의 표·모듈 0), 내부 API 키 메서드 안, 원격 503 변환·트랜잭션 밖, 분류·출품 응답 옛 컨트롤러와 같음, 관련 196건 |
| 2026-09-24 | 4단계 마일스톤 | `3ce9f32..72b4c37` | **🔴 1건** — Artwork 를 `docker pause` 로 멈추면 랭킹이 읽기 트랜잭션 안에서 화풍 목록을 기다려 풀이 마르고 이미 받은 pair 의 pick 이 10~30초·실패 → `652e571`. 통과: 투표 흐름이 evaluation-service 에서(app 접근 0), artwork-service 중단 중 pick·finish 200, 공개→후보 0.2초, 닉네임 세 수신처, 가짜 체인 보상·장애 뒤 재전송, 제재 보류, route_check 90/90, 읽기 모델 대조 0, 내부 API 735건 우회 0. 🟠 화풍 목록 테스트 없음(→ 추가), 🟡 설계 §4.3·결정 #26·seed 회원 읽기 모델(→ 정정), ⚪ 서비스 기동 로그의 자동 생성 비밀번호(로그인 방식이 모두 꺼져 쓸 곳 없음) |
| 2026-09-24 | 4단계 마일스톤 🔴 수정 | `652e571`, `60db3ab` | 화풍 목록 비동기화. 검증: 느린 Artwork·풀 3개·랭킹 40건 동시 — 수정 전 pick 30초 뒤 500·Artwork 호출 30번 → 수정 후 랭킹 모두 200(최대 0.78초), pick 0.73초, 호출 1번. 테스트 픽스처(가짜 Artwork 화풍 번호)를 기동 전에 정하게 고침 |
| 2026-09-24 | 6 ① 제재 → Identity 원격 | `35a5a56` | outbox·relay·스위치(결정 #30). 3건(커밋 뒤 전달, 마지막 의도만, 장애 재시도·409 닫기) + 관리자·마이그레이션·투표 완료 29건 |
| 2026-09-24 | 6 ② 공용 DB 계정 물러남 제거 | `07ec13a` | 결정 #31. 서비스 기동 테스트 12건 |
| 2026-09-24 | 6 ③ Studio 토큰 내역 제공 | `64deef9` | studio-service 기동 테스트(키 없이 401) |
| 2026-09-24 | 6 ④ Infra 인계 문서 | `8f2be5d` | 문서 |
| 2026-09-24 | 6단계 커밋 검증 | `652e571..f230dac` | **진행 가능.** 🟠 relay 가 경로 없음 404 를 없는 사용자로 닫음, 기록·보내기 스위치가 하나 → `113b997`. 🟡 상태 칸 지연 서술·토큰 내역 남은 원천·호스트 app 플래그(→ 정정), app 의 `identity.users` 설정 쓰기는 주인이 정해져 있어 옮길 수 있음(→ 6 ⑤) |
| 2026-09-24 | 6 ⑤ 내 정보 계정 칸 쓰기를 Identity 로 | `37dd63e` | 결정 #32. 원격 왕복 3건(읽기·쓰기·사진 지우기, 닉네임 중복 409 전달, 키 없는 내부 호출·경로 변형 거절) + 로컬 51건 |
| 2026-09-24 | 6단계 후속 커밋 검증 | `f230dac..37dd63e` | **진행 가능.** 🟠 Spring 이 경로 없음도 `RESOURCE_NOT_FOUND` 404 로 답해 relay 가 여전히 구분 못 함 → `cf19e39`(Identity 내부 API 의 없는 사용자는 `USER_NOT_FOUND`). 🟡 비활성 계정 403 을 503 으로 바꿈(→ 넘김), 일지 옛 클래스 이름(→ 정정). 확인: 설정 저장이 두 번의 쓰기로 나뉜 것은 입력 오류가 쓰기 전에 걸러져 받아들일 만함, 응답 모양 같음 |
| 2026-09-24 | 5·6단계 마일스톤 | `72b4c37..f230dac` | **진행 가능.** Studio 경로는 studio-service·artwork-service 가 답하고 app 0건, `aicc_studio` SQL 329건 모두 studio 표·권한 거절 0, 결과 재배달에도 작품 하나, Artwork 중단 중 결과는 재기동 35초 뒤 SUCCEEDED, 정산 CONFIRMED·PENDING·400·멱등, Identity 중단 시 503 → 복구, route_check 89개 gateway = 직접·502 0·옛 app 과 상태 차이 0, 내부 API 609건 우회 0, 정지 4.5초 만에 Identity 반영·중단 뒤 재전송, 4단계 🔴 두 건 회귀 없음. 🟠 1단계에서 넘긴 🟡(보상 재전송 상한, 가입 보상 PENDING 경고)가 빠짐 → 막힘 표에 정책 결정으로 적음. 🟡 화풍 목록 주기 갱신·compose 공용 계정·studio extra_hosts·장애 영향 서술 → 고침 |
| 2026-09-24 | 6 ⑥ 보상 청구 상태·게임 제재 | `4b12d9f` | 결정 #33. V47. 투표·게임 재전송 상태 전이, 409·400 은 오류 코드까지 맞을 때만 영구 거절, 게임 응답 `reward` |
| 2026-09-24 | 6 ⑦ 보상 운영 재처리 | `1326f30` | 같은 claimId 로 다시 보내기, Blockchain 에 이미 있으면 전달로 닫기 |
| 2026-09-24 | 6 ⑧ 검수 → Artwork | `3b86bd9` | 결정 #34. V48 |
| 2026-09-24 | 6 ⑨ 제재 정책 → Identity | `196f8f6` | 결정 #35(#6·#30 대체). V49, 제재 원격 왕복 |
| 2026-09-24 | 6 ⑩ 열람권·출처 → Artwork | `883d15c` | 결정 #36. V50 |
| 2026-09-24 | 6단계 결정 반영 커밋 검증 | `87466e4..196f8f6` | **🔴 1건** — SET SCHEMA 로 옮긴 표에 서비스 계정 권한이 없음 → `213d958`(V51). 🟠 토큰 내역이 보류·실패 청구를 셈 → 같은 커밋. 🟡 운영 목록 상태 필터 없음(→ `88551d2`), 인계 문서 migration 범위(→ 정정), REJECTED·VOIDED 도 전달로 닫는 이유(→ 결정 #33 에 적음), 관리자 회원 목록의 교차 읽기(→ ⑪에서 없앰) |
| 2026-09-24 | 6 ⑪ 토큰 내역 서버 측 조립 | `31726a2` | 결정 #37. 계약 문서 `msa-composition-api.md`. 로컬 21건 + 원격 왕복 4건(시간순 병합·쪽 경계, 한 조각 장애 시 부분 응답, 필터 조각 장애 503, 해시 실패) |
| 2026-09-24 | 6단계 조립 커밋 검증 | `196f8f6..31726a2` | **진행 가능.** 🟡 조각 스위치 설명이 실제와 다름, 인계 문서 7·130행, 해시 조회만 실패해도 누계 0 → ⑫에서 고침 |
| 2026-09-24 | 6 ⑫ 관리자 조회 서버 측 조립 | (이 커밋) | 결정 #37 §3. 회원 목록·대시보드·화풍 지표를 Identity·Artwork·Evaluation·Studio 조각으로, 화풍 켜고 끄기를 Artwork 내부 API 로. 같은 프로세스 3건·원격 왕복 3건·일부 장애 3건 |
| 2026-09-24 | 6단계 관리자 조립 커밋 검증 | `31726a2..69f4f65` | **진행 가능.** 🟠 101자 넘는 검색어가 MSA 모드에서만 503 → 빈 목록으로 맞춤, `MyWalletService` Javadoc 자리 → 고침. 🟠 한 줄만 돌려주는 응답(제재 적용·화풍 켜고 끄기)에는 `unavailable` 칸이 없어 통계 조각이 죽어 있으면 0 이 표시 없이 내려간다 — 화면 스키마가 1:1 이라 넘김(목록을 다시 불러오면 `unavailable` 이 보인다). 🟡 화풍 평균 레이팅 기준 차이(결정 #37 에 적음). 옛 SQL 과 숫자 대조 같음. 전체 테스트 805건 통과 |
| 2026-09-24 | 6단계 결정 반영 마일스톤 | `87466e4..5eee002` | **진행 가능.** V46→V51 업그레이드 뒤 서비스 5개 전용 계정 기동·권한 거절 0, 검수·보상 운영 목록·재처리(`ALREADY_ACCEPTED`·`REQUEUED` 1회 제출)·제재 → 보상 자격·게임 `reward`(장애 뒤 2분 40초에 DELIVERED), 조립 4화면이 조각 API 로(app 은 남의 표 SQL 0), 서비스 하나씩 멈춰 `unavailable`·503·복구, route_check 92개 차이 0·502 0, 내부 API 15개×경로 변형 10종 2xx 0, 이전 🔴 회귀 없음. ⚪ 관리자 자기 제재 가능, 대문자 `/INTERNAL` 은 app 이 401·403, app 이 Identity 이벤트로 artwork·evaluation 읽기 모델에 계속 씀(app 걷어낼 때 없앰) |
| 2026-09-24 | 6 ⑬ 이벤트 전달 404·영구 거절 코드 | `90fdbdb` | `PermanentRejections`: 받는 쪽이 준 구체적인 오류 코드(이벤트 400 `VALIDATION_FAILED`·`INVALID_REQUEST`, 가입 보상 409 `IDEMPOTENCY_CONFLICT`)만 FAILED, 404·목록 밖 코드는 재시도. 세 relay 에 **수신 경로 404 → 복구** 시나리오(PENDING 뒤 DELIVERED) 12건 |
| 2026-09-24 | 6 ⑭ MinIO 오류 구분·등록 트랜잭션 | `427565d` | S3 읽기: `NoSuchKey`+버킷 있음만 객체 없음, 연결 실패·시간 초과·5xx·버킷 없음·403 은 503(단위 4건). **MinIO 일시 장애 → 복구**: Artwork 503·행 없음 → 다시 부르면 등록, Studio 잡은 `RESULT_RECEIVED` 로 기다리다 SUCCEEDED(객체가 실제로 없을 때만 `STORAGE_MISSING`). **느린 MinIO(0.6초) 동안 DB 풀**: 등록 3건이 동시에 기다리는 동안 트랜잭션 없음·스레드에 묶인 연결 없음·풀 사용 중 연결 0(18번 표본, 풀 10), 같은 바이트 3건은 unique 충돌 뒤 한 작품 |
| 2026-09-24 | 6 ⑮ 제재 전이와 정지 원인 | `b3eaf38` | V52 `account_suspended_by_sanction`. **SUSPENDED → REVIEW** 계정 ACTIVE·보상 허용, **SUSPENDED → REWARD_BLOCKED** 계정 ACTIVE·보상 차단, 계정 상태 명령으로 따로 정지된 계정은 REVIEW·NORMAL 로도 그대로, 탈퇴 계정은 그대로 — 4건 |
| 2026-09-24 | 6 ⑯ Gateway readiness | (이 커밋) | `/actuator/health` 는 nginx 생존만. `/actuator/health/ready/<서비스>` 가 각 서비스 readiness(`readinessState`+`db`)를 전달. 실제 `msa.conf` 로 nginx 를 띄워 확인: 준비된 서비스 200, 서비스가 준 503 전달, 연결 불가 503 DOWN, 기존 경로 전달 유지. 처음 넣은 설정이 지시어 중복으로 nginx 를 못 띄우는 것을 이 확인에서 잡았다. app 이 `/actuator/health/**` 를 401 로 막던 것을 엶 |
| 2026-09-24 | 6 ⑬~⑯ 커밋 검증 | `5eee002..3a3fbb6` | **🔴 1건** — `UserProfileReadModelTests` 가 코드 없는 400 을 FAILED 로 기대(새 규칙에선 재시도) → `8ba8f07`. 🟡 상태 명령으로 복구해도 제재 정지 표시가 남음 → 복구 때 표시를 지움, Studio 409 코드 확인 테스트 없음 → 추가, ⚪ 중복 import → 정리(이 커밋). 요구 기준 5가지(이벤트 코드 목록·MinIO 실제 객체 없음만 영구·등록 읽기 트랜잭션 밖·두 제재 전이·Gateway health 뜻과 readiness 검사 대상) 충족. 전체 테스트 821건 중 1건 실패(위 🔴) |
| 2026-09-24 | 6 ⑰ 내 프로필·공개 프로필 조립 | (이 커밋) | 결정 #37 §5. Identity `profile-card`·Evaluation `evaluation-profile`(창작자 랭킹과 같은 읽기 모델)·Artwork `artwork-profile` 조각, app `JdbcMyProfileQuery` 교차 SQL 삭제. 같은 프로세스 23건(기존 프로필·멘토 테스트) + 원격 왕복 16건(기존 두 테스트를 원격 모드로 상속) + 조각 장애 503·없는 사람 404 2건 |
| 2026-09-24 | 6 ⑱ 작품 성적 리포트 조립 | (이 커밋) | 결정 #37 §6. Artwork `report-works:batch-get`(작품 상태·해시태그)·Evaluation `…/report`(레이팅·경기 기록) 조각, 상대 창작자는 app 사용자 읽기 모델. app `JdbcWorkReportQuery` 교차 SQL 삭제, 해시태그를 한 번만 모은다. 같은 프로세스 8건 + 원격 왕복 8건(기존 테스트 상속) |
| 2026-09-24 | 6 ⑲ 내 설정의 멘토 자격 | (이 커밋) | `JdbcMentorSettingsStore.qualifiedByRecord` 의 artwork·evaluation 교차 SQL 을 Evaluation 프로필 조각 판정으로. 같은 프로세스 15건(설정·멘토 자격) + 원격 왕복 9건(설정 테스트 상속) |
| 2026-09-24 | 6 ⑰~⑲ 커밋 검증 | `ae016f5..386a74f` | **진행 가능.** 옛 SQL 과 숫자 대조 같음(차이는 성적의 읽기 모델 지연 — 창작자 랭킹과 같은 성질). 🟡 내 설정이 Evaluation 장애에 503·자격 하나에 전체 순위 계산 → 가벼운 `mentor-qualification` 조각·응답 없으면 자격 없음, 🟡 결정 #37·#23 문구 → 고침, ⚪ 비공개 프로필이 조각 장애 때 503 → 카드 직후 404(이 커밋). 별칭 비교 테스트가 서명 시각 초 경계에서 흔들리던 것 고침. 전체 테스트 859건 통과(`386a74f`) |
| 2026-09-24 | 6단계 최종 ① 자기 제재 금지·`unavailable` | `4036437` | 관리자 자기 제재 403 `SELF_SANCTION_FORBIDDEN`(app·Identity 둘 다), 한 줄 응답(제재 적용·화풍 켜고 끄기)에도 `unavailable`, 빠진 숫자는 0 이 아니라 null |
| 2026-09-24 | 6단계 최종 ② 정지 즉시 반영 | `881d898` | 결정 #38. 공통 인증 필터가 요청마다 Identity 로 계정 상태를 묻는다(`RemoteAccountStatusGate`). 확인할 수 없으면 503 |
| 2026-09-24 | 6단계 최종 ③ app 교차 읽기 제거 | `4658b0c`·`1045860`·`4b98327` | 사용자 조회 → `IdentityUsers` 포트(MSA 는 Identity 내부 API), 작품 등록 요청·재확인 worker → Artwork, app 은 Identity 이벤트를 자기 `user_profiles` 에만 쓴다 |
| 2026-09-24 | 6단계 최종 ④ Mentoring 서비스 | `3aee40d`·`dc01985` | 결정 #39. `modules/mentoring`·`services/mentoring-service`(8086), V53 `mentoring` schema·회원 읽기 모델, 멘토 후보·상세는 Evaluation API, 작품은 Artwork API. 검증 🔴 원격 호출을 읽기 트랜잭션 안에서 기다림 → `dc01985` |
| 2026-09-24 | 6단계 최종 ⑤ 멘토링 체인 실패 재처리 | `9e5423b`·`f5d8e29` | 결정 #40. 체인 `requests(uint256)` 상태가 REQUESTED 일 때만 같은 요청을 다시 연다. 아니면 INVESTIGATE, 감사 기록(V54). 검증 🔴 응답을 잃으면 실패 표시가 남음 → `f5d8e29` |
| 2026-09-24 | 6단계 최종 ⑥ 가입 보상 PENDING 감시 | `810941d` | 결정 #41. 10분 넘은 PENDING·FAILED 수 → `SIGNUP_REWARD_PENDING_OVERDUE`/`RECOVERED` 로그, `GET /internal/v1/ops/signup-rewards/overdue`, Jenkins `signup-reward-watch` |
| 2026-09-24 | 6단계 최종 ⑦ local 전용 경로 | `e6edd3b` | `LocalOnlyRoutesTests`: local 이 아닌 프로필에서 `/api/auth/local/**`·업무 `/dev/**` 404 |
| 2026-09-24 | 6단계 최종 ⑧ 배포 전 migration·제한 계정 | `f578fb4`·`2378cf5` | 결정 #42. `tools/db-migrator`(app V1~V54, Blockchain V1~V5), `aicc_app`·`aicc_blockchain_runtime`, `FLYWAY_ENABLED=false` |
| 2026-09-24 | 6단계 최종 ⑨ 프론트 | `ebc7040` | `/api/users/me/*`, `unavailable` 안내·빠진 칸 `-`, 토큰 내역 1000줄 400, `SELF_SANCTION_FORBIDDEN`, `/admin/rewards`. verify 617건·build 통과 |
| 2026-09-24 | 6단계 최종 ⑩ 06_Infra MSA 배포 | `8799c8f` | `STACK_MODE=msa`: Gateway·서비스 6개·migration 단계, 순서 교체·되돌림, readiness 점검, 호스트 nginx 가 `/api/auth/local/`·`/internal/` 차단 |
| 2026-09-24 | 6단계 최종 ⑦~⑩ 커밋 검증 | `f578fb4..8799c8f` | **진행 가능.** 🟡 모놀리스로 되돌리는 설명이 사실과 다름, `blockchain-postgres` 백업 없음, 계정 스크립트가 기존 역할 비밀번호를 안 맞춤, 문서 → `aa23c46`·`05ad407` |
| 2026-09-24 | 6단계 최종 ⑪ 스택 검증 중 수정 | `df75238`·`926a264`·`aa23c46`·`fbaeb5b` | local 프로필 evaluation-service 가 청구 번호 범위 설정 없이 기동 실패 → 서비스 설정에 추가. 로컬 로그인이 `aicc_app` 으로는 `identity` schema 를 못 읽어 500 → identity 모듈로 옮겨 identity-service 가 답함. 전체 테스트가 테스트 JVM 기본 힙 512MB 에서 끝 무렵 OOM → 1.5GB |
| 2026-09-24 | 6단계 최종 ⑪ 커밋 검증 | `8799c8f..05ad407` | **진행 가능.** 🟡 identity-service 가 local 이 아닌 프로필에서 `/api/auth/local/**` 를 보안 설정으로 막지 않음(컨트롤러 `@Profile` 과 호스트 nginx 만) → local 이 아니면 거절(dev 프로필로 띄워 올바른 키도 401 확인). 🟡 인계·현황 문서 표현 → 정정 |
| 2026-09-24 | 6단계 최종 전체 테스트 | `a38e9d8` | 887건 통과, `verifyServiceBoundaries` 통과. 앞선 실행에서 `ArtworkOwnershipBoundaryTests` 1건 실패(app 이 `artwork.internal` import) → `a38e9d8` |
| 2026-09-23 | 0 전체 테스트 | `90b536d` | 672건 통과 (app 503, evaluation 123, blockchain 18, identity 18, artwork 8, blockchain-service 2), `verifyServiceBoundaries` 통과 |

## 막힘·보류
6단계 완료 조건("app 의 route 가 모두 새 서비스로 이동", "공용 DB 계정과 교차 schema 권한 제거")은 아래 결정 없이는 끝낼 수 없다.
상위 설계 §10 이 "소유권이 정해지지 않은 API 를 임의로 한 서비스에 묶지 않고 전환 전에 확정한다" 고 해서 추천안으로 정하지 않았다.

| 무엇 | 왜 | 시도한 것 |
|---|---|---|
| ~~Admin 서비스를 만들지, 검수·제재 기록의 주인~~ | **해결(2026-09-24 사용자 결정)** — Admin 서비스 없음, 검수는 Artwork(#34), 제재 정책은 Identity(#35), 관리자 조회는 app 이 조각으로 조립(#37) | — |
| ~~Mentoring 서비스(`/api/mentors/**`, `/api/mentorings/**`, `mentoring_threads`, `mentor_settings`)~~ | **해결** — 결정 #39(`3aee40d`). 설계 §10 미정이었다. 멘토 찾기가 evaluation·artwork 표를 JOIN | Identity 쪽은 포트(`MentorSettingsStore`)로 이미 떼었다(2b) |
| ~~프롬프트 열람권·작품 출처의 주인~~ | **해결** — 결정 #36 | — |
| ~~내 프로필·공개 프로필·리포트의 조립~~ | **해결** — ⑰·⑱. 토큰 내역·관리자 조회는 조각 조립으로 옮겼다(결정 #37). 내 프로필·공개 프로필·리포트는 아직 app 이 identity·artwork·evaluation 표를 SQL 로 읽는다 | 같은 조각 방식(`msa-composition-api.md`)으로 옮기면 된다 — 결정은 이미 있다(#37 "여러 도메인 조회는 서버 측 조립") |
| ~~제재 전파 지연·장애 때 보상 정책, Access Token 최대 15분 통과 허용~~ | **해결** — 결정 #38(`881d898`), 정지 0.24초 만에 기존 토큰 차단 확인. 설계 §9 단계 6·§11 | 지금은 원격 판정 실패 시 finish 503, 정지는 다음 토큰 갱신에서 끊김 |
| ~~`/api/me/**` 별칭·`/api/auth/local/**`·`/dev/**` 정리 시점~~ | **해결** — 프론트가 새 경로로(`ebc7040`), local 전용(`e6edd3b`). `/api/me/**` 별칭은 새 프론트 배포 뒤 지운다. 프론트 배포에 맞춰야 한다 | — |
| ~~보상 재전송이 계속 실패할 때~~ | **해결** — 결정 #33(30번·약 24시간 뒤 FAILED, 관리자 재처리) | — |
| ~~가입 보상 PENDING 경고(1단계 ① 검증 🟡)~~ | **해결** — 결정 #41(`810941d`). relay 가 아무 데도 켜지지 않으면 가입 보상이 PENDING 으로만 쌓이고 알림이 없다. 경고는 relay 를 켠 프로세스가 아니라 운영 감시에서 봐야 한다 | 인계 문서 §3 이 identity-service 에서 relay 를 켜도록 적었다. 감시 쿼리: `SELECT count(*) FROM identity.identity_outbox WHERE status = 'PENDING' AND created_at < now() - interval '10 minutes'` |
| ~~멘토링 지급·반환이 REJECTED·VOIDED 로 끝난 요청의 복구 절차(1단계 ③ 검증 🟡)~~ | **해결** — 결정 #40(`9e5423b`). 끝난 요청을 되살리는 경로가 없어 운영 절차(수동 재요청)가 필요하다 | 실패 표시 해제 뒤 CONFIRMED 면 기록되는 테스트는 있다 |
| 운영 전환(실데이터 이관, public 레거시 blockchain 표 삭제, 공용 계정 권한 회수, ES256 키 배포, `06_Infra` 편입) | Infra·운영 승인이 필요하다(작업 지시서 §8: 배포 범위 밖) | [`msa-infra-handoff.md`](msa-infra-handoff.md) 로 넘길 것을 정리했다 |

## 1단계로 넘긴 것
- ~~원격 모드 동작 확인~~ → ⑦ 에서 가짜 체인으로 가입·투표 보상, 작품 등록, 멘토링 지급을 끝까지 확인(아래 「원격 모드 스택 검증」). 멘토링 반환·게임 보상은 스택에서 따로 태우지 않았다(통합 테스트가 본다)
- ~~이관 스크립트~~ → ⑥ 에서 기존 `scripts/blockchain-*.psql` 을 로컬 검증(합성 6건, `cmp` 일치, 재실행 차단, 시퀀스·자기 참조 보존, 내부 API 조회). 결과는 `docs/database/blockchain-db-cutover.md` 「로컬 검증」, 표본은 `scripts/msa-verify/blockchain-cutover-seed.sql`
- ~~이슈 3번~~ → 1단계 ② 에서 해결: 장애 시 `REWARD_STATUS_UNKNOWN` 으로 완료, V31 `reward_dispatched_at` + `RemoteRewardDispatchReconciler` 재전송. 게임은 전에 로그만 남기고 보상이 사라졌다
- ~~이슈 11번~~ → 1단계 ③ 에서 해결: V32 `chain_failure_status`·`chain_failed_at`, 재검사 제외, 운영 로그 코드
- ~~이슈 6번 잔여~~ → 1단계 ① 에서 해결: 지갑 연결은 항상 outbox 에 기록, 트리거 포트·구현 삭제
- ~~`JdbcMyWalletQuery` 로컬 SQL~~ → 1단계 ④ 에서 제거. app 코드에 Blockchain 소유 표 SQL 0건
- ~~`SignupRewardModeCheck` 주석~~ → 1단계 ① 에서 클래스째 삭제
- 🟡 (① 검증) relay 가 아무 데도 없으면 가입 보상 이벤트가 PENDING 으로만 쌓이고 알림이 없다. 배포 구성에서 identity-service relay 를 반드시 켠다 — 6단계 운영 정리 때 오래된 PENDING 경고 로그를 검토
- ~~⚪ `BlockchainRemoteClient.signup()` 죽은 코드~~ → ④ 에서 제거
- ⚪ (① 검증, 범위 밖) `06_Infra/docker-compose.yml` 이 `BLOCKCHAIN_ENABLED=true` 를 넘겨 이 브랜치의 app 은 그 구성으로 뜨지 않는다(`BlockchainModeGuard`). 배포는 범위 밖이라 기록만 한다
- 🟡 (② 검증) 보상 재전송 worker 는 지속 5xx·잘못된 응답 본문에 시도 상한·백오프가 없다. 1분 50건으로 묶여 부하는 작다. 6단계 운영 정리 때 상한·FAILED 상태를 검토
- 🟡 (② 검증) 원격 모드가 꺼진 동안(Noop) 제재 보류는 기록되지 않는다. 나중에 원격 모드를 켜면 그 기간 청구는 V31 백필로 이미 "보냄"이라 영향 없음 — 단, V31 적용 뒤 원격 모드를 끈 채 쌓인 청구는 켤 때 그 시점 제재 기준으로 판단된다
- ~~🟡 (⑤⑥ 검증) 이관 선행 조건: 보상 미연결 기간 청구 누락, dev 소급 미완료~~ → ⑦ 커밋에서 이관 절차 선행 조건 4·5 로 추가
- 🟡 (③ 검증) 멘토링 지급·반환 실패 표시를 지워도 Blockchain Service 의 요청이 REJECTED·VOIDED 면 다시 표시된다. 끝난 요청을 되살리는 경로가 없어 실제 복구 절차는 6단계 운영 정리에서 정한다(문서에 명시, 표시 해제 뒤 CONFIRMED 면 기록되는 테스트 추가)
- ⚪ gateway `/actuator/health` 는 nginx 고정 200 이라 upstream 이 죽어도 healthy 다
- ~~🟠 테스트 부족: 열람권 내부 API·`promptHasAccess` 오류 변환~~ → ⑤ `BlockchainPromptAccessHttpTests` 4, `BlockchainRemoteClientTest` 9, 경로 우회 목록에 열람권 추가. ~~🟠 (② 검증) 제재 중 완료가 `withheld` 를 부르는지~~ → ⑤ `PlayFinishApiTests` 1. ~~`MyWalletApiTests` 원격 모드·프롬프트 줄~~ → ④ 에서 원격 모드로 전환, 게임·프롬프트 사례 추가 (이슈 7번)

## 2a단계로 넘긴 것
- ~~🟡 identity-service 설정이 기존 app 과 다르다~~ → 2a ② 에서 compose `env_file: ../.env` 로 해결(결정 #8). `infra/.env.example` 에 OAuth 키(`SSAFY_*`·`GOOGLE_*`·`KAKAO_*`)가 없고, `compose.msa.yml` 이 `*_REDIRECT_URI`·`*_LOGIN_SUCCESS_URI`·`*_LOGIN_FAILURE_URI`·`JWT_ISSUER`·`JWT_AUDIENCE`·토큰 TTL·쿠키 이름을 넘기지 않는다. 그래서 gateway 뒤에서 소셜 로그인 3종(`GET /api/auth/{ssafy,google,kakao}/login`)이 500 이다. 호스트 app 은 `application-local.yml` 의 `optional:file:.env` 로 **실행 디렉터리의** `.env` 를 읽어 값을 받으므로, `02_Backend` 에서 띄우면 302 가 난다
- ~~⚪ 검증 메시지 언어가 로케일을 따른다~~ → 2a ② 에서 `spring.web.locale: ko_KR`(app·identity). `Accept-Language` 가 없으면 호스트 app 은 한국어, 컨테이너 identity-service 는 영어. 컨테이너에 기본 로케일을 주거나 기본 메시지 로케일을 고정한다

## 원격 모드 스택 검증 (가짜 체인)
- `scripts/msa-verify/e2e/fake_chain.py <포트>` — listener(`POST /ops/*`)와 JSON-RPC(`POST /`)를 흉내 낸다. 제출마다 txHash 를 만들고, 영수증에 경로별 컨트랙트 주소와 `WorkRegistered`·`Released`·`Refunded` 로그를 붙인다. 환경변수 `CONTRACT_TOKEN_ADDRESS`·`CONTRACT_WORK_ADDRESS`·`CONTRACT_ESCROW_ADDRESS` 가 compose 와 같아야 한다. **Java HTTP 클라이언트는 chunked 로 보낸다** — 가짜 서버가 이를 읽어야 한다(처음에 못 읽어 전부 실패했다)
- `scripts/msa-verify/e2e/seed.sql` — 창작자·요청자, 투표 후보 작품 4, 등록 대상 작품 1(AI 분석 성공·검수 통과·AI 대표 화풍·keccak 해시), 답변된 멘토링 스레드 1
- `scripts/msa-verify/e2e/flows.py` — gateway 로 로컬 로그인 후 `link <지갑>`·`vote <styleId>`·`wallet`·`provenance <작품>`
- 순서: `compose.yml` → 가짜 체인(호스트 18545) → app(18080, `BLOCKCHAIN_REMOTE_ENABLED`·`WORK_REGISTRATION_ENABLED`·`WORK_CONFIRMATION_RECEIVER_ENABLED`·`MENTORING_RELEASE_ENABLED`=true, reconciler 지연 15s) → seed → `compose.msa.yml up --build` (env: listener·RPC 를 `http://host.docker.internal:18545`, `CHAIN_RECEIPT_POLL_ENABLED`·`WORK_REGISTRATION_ENABLED`·`WORK_CONFIRMATION_RELAY_ENABLED`·`MENTORING_RELEASE_ENABLED`=true, `ARTWORK_SERVICE_BASE_URL=http://host.docker.internal:18080`)
- Git Bash 에서 `docker exec ... psql` 경로 인자가 바뀌지 않게 `MSYS_NO_PATHCONV=1` 을 붙인다. 단 `--env-file` 경로는 `cygpath -w` 로 넘긴다
- 문서 편집 주의: Python 으로 파일을 쓸 때 `newline=''` 로 원래 줄바꿈을 지킨다. CRLF 파일에 `
` 기준 치환을 하면 조용히 안 바뀐다(이 일지가 한 번 그랬다)

## 6단계 최종 검증 (2026-09-24, 로컬 Docker 스택·가짜 체인)

개발 환경 검증이다. 운영 DB·실제 체인·외부 서비스에는 접근하지 않았다.

- **기동**: `compose.yml`(Postgres·Redis·MinIO) + RabbitMQ + 가짜 체인(18545) → `compose.msa.yml up --build`. `app-migrator`(V1~V54)·
  `db-accounts`·`blockchain-migrator`(V1~V5)·`blockchain-db-account` 모두 종료 코드 0, 서비스 6개 healthy. 호스트 app(18080)은
  `aicc_app`·`FLYWAY_ENABLED=false`·`SPRING_JPA_HIBERNATE_DDL_AUTO=none`·worker 전부 끔·원격 스위치 전부 켬. `gateway_ready.sh` 7개 200
- **route_check(전체 94개)**: gateway = 소유 서비스 직접, 502·연결 오류 0. 다른 것 8개는 모두 503 이고 gateway·직접이 같다(로컬에 없는 AI 서버:
  `/api/coach/*` 7개, `analysis/retry`). 500 은 OAuth 키가 없는 소셜 로그인 2개와 CSV 경로에 JSON 을 요청한 `/api/seasons/matches`
  (원래 있던 동작). **app 로그 권한 거절(42501)·오류 0건**, 서비스 6개 권한 거절 0건(studio 오류는 로컬에 GPU 큐가 없어서)
- **정지 즉시 반영**: 관리자 A 가 사용자 B 를 SUSPENDED → 0.24초 뒤 B 의 기존 토큰으로 보낸 요청이 identity·app(토큰 내역·프로필)·
  artwork·studio·mentoring·evaluation 모두 401. NORMAL 로 되돌리면 다시 200. 자기 제재 403 `SELF_SANCTION_FORBIDDEN`.
  가입 직후 사용자는 app 읽기 모델에 이벤트가 닿기 전까지 제재 대상 조회가 404 다(몇 초, 읽기 모델 지연)
- **서비스 하나씩 중단·복구**(관리자 화면 14개 경로):
  - artwork: 토큰 내역 `unavailable=[PROMPT_BUY, PROMPT_SELL]`, 대시보드·회원 `[ARTWORK]`, 내 프로필·화풍 503, `/api/works` 504
  - evaluation: 토큰 내역 `[GAME, VOTE_SESSION]`, 대시보드·회원·화풍 `[EVALUATION]`, 내 프로필·멘토 목록 503, 보상 목록 504
  - studio: 토큰 내역 `[STUDIO_GENERATE]`, 대시보드 `[STUDIO]`, 잔액 504
  - mentoring: 토큰 내역 `[MENTORING_EARN, MENTORING_PAY]`, 내 프로필·설정 503, 멘토 목록·체인 실패 목록 504
  - blockchain: 조회 화면 영향 없음
  - identity: 로그인이 필요한 경로 모두 503(정책 3), 공개 작품 목록 200
  - 각각 재기동 8~24초 뒤 모든 경로가 기준과 같다(빠진 칸 0 으로 지어낸 것 없음)
- **계정 스크립트**: `aicc_mentoring` 비밀번호를 일부러 틀어 mentoring-service 가 기동 실패하게 한 뒤 `db-accounts` 재실행 → healthy
- **스택 검증 중 고친 것**: 6단계 최종 ⑪

## 첫 전환 리허설 (2026-09-24, 로컬 Docker)

운영 전환을 실행한 것이 아니다. `06_Infra` 스크립트를 Jenkins 와 같은 방식(리눅스 컨테이너에서 docker 소켓·같은 경로 배포 폴더)으로 돌렸다.
전환 전 상태는 `origin/dev` 의 backend 이미지와 `06_Infra` 스크립트로 V27 모놀리스를 띄우고, 공용 DB 에 체인 요청 4건(확정·대기·
제출 중·거절)과 시도 2건을 넣어 만들었다. `.env` 는 가짜 값이고 체인 RPC 는 닿지 않는 주소다.

| 시험 | 결과 |
|---|---|
| `STACK_MODE=msa`·첫 전환 전 일반 배포·`--base` | 둘 다 아무것도 바꾸기 전에 멈춤. 롤백 지점 없음, 옛 backend 그대로 |
| MSA 코드를 `STACK_MODE=monolith` 로 배포 | 파일 동기화 전에 멈춤(compose 파일 해시 같음) |
| C: freeze → export → prepare → abort | 옛 backend 가 전환 전 compose 정의로 healthy, 공용 DB V27·4건·2건 그대로, Blockchain DB 볼륨 삭제 |
| A: export 뒤 원본에 1건 추가(쓰기 차단이 샌 경우) | import 대조는 통과(같은 스냅숏), `deploy.sh --cutover` 가 재대조에서 멈춤(상태별 건수·행 해시 차이 표시), 공용 DB V27, 롤백 지점 없음 |
| A: reset-target → export → import → `--cutover` | 5건 대조 통과, V27 → V54, 서비스 7개·gateway 기동 |
| A: mentoring 중단 → health-check 실패 → `--rollback` | health-check 실패, `--rollback` 이 이미지 롤백을 거부하고 복구 방법 안내, 롤백 지점 유지 |
| A: 옛 이미지를 옮겨진 schema 에 기동 | 종료 코드 1, `Schema validation: missing table [ai_analysis_job_tags]` — 자동 이미지 롤백이 안 되는 근거 |
| A: `restore`(`--yes` 없으면 거부) → `restore --yes` | 공용 DB 를 freeze 백업으로 다시 만듦(V27, 요청 4건 — export 뒤 추가한 1건은 백업 뒤라 사라짐), identity schema 없음, 옛 backend healthy, gateway·서비스·Blockchain DB·롤백 지점 정리 |
| B: freeze → export → prepare → import → `--cutover` → health-check → `--commit` | 모두 통과, `.msa-active` 생성, 작업 폴더 `cutover.done-*` |
| B: 확정 뒤 일반 배포(new2) → `--rollback` | Jenkins 경로 통과(첫 전환 가드 해제), `schema_before=54` 기록, 이미지 롤백으로 new1 복귀 |
| health-check 가 멈춘 blockchain-service 를 잡는지 | 처음엔 "아직 배포되지 않음"으로 건너뜀(`compose ps -q` 가 실행 중만 봄) → `-a` 로 고친 뒤 실패로 잡음 |

- 검증(`82178cd..4dc0b47`) **🔴 2건** → 고친 뒤 다시 리허설했다(아래 표).
  - 전환 창을 병합 전 브랜치로 열면 Jenkins 가 도는 것은 가드가 없는 옛 `deploy.sh` 다 → 순서를 「`.env` 준비 → 병합 → 전환 창」으로 바꿨다.
  - restore 의 "손실 없음"은 틀렸다(전환 배포 뒤 blockchain-service·gateway 가 쓴다) → restore 가 Blockchain DB 를 이관 직후 대조값과 비교해 바뀌었으면 멈추고 덤프를 남긴다. 문서에 잃는 것을 적었다.
  - 🟡 `--after-commit` 이 실행 불가 → 없앴다(확정 뒤 복원 거부). `app-migrated` 를 migration **전에** 쓴다. `--cutover` 검사를 배포 준비 앞으로 옮기고 잘못된 조합(`--base`, 서비스 없음)을 거부한다.

| 재리허설 | 결과 |
|---|---|
| `--cutover --base`, `--cutover` 에 서비스 없음 | 둘 다 아무것도 바꾸기 전에 멈춤 |
| import 뒤 Blockchain DB 요청 하나를 SUBMITTING 으로 바꿈(blockchain-service 가 일한 경우) → `abort` | `app-migrated` 가 있어 거부, restore 로 안내 |
| → `restore --yes` | 대조 차이(상태·진행 중 건수·행 해시)를 보여 주고 멈춤 |
| → `restore --yes --discard-chain-progress` | Blockchain DB 덤프(권한 600, 바뀐 행 포함)를 남기고 공용 DB V27·요청 4건으로 복원, 옛 backend healthy |
| 재검증(`4dc0b47..b518843`) 🔴: restore 가 실행 중인 Blockchain DB 만 찾아 멈춘·지워진 컨테이너면 대조·덤프 없이 볼륨을 지움 → 볼륨이 있으면 다시 붙여 healthy 까지 기다린 뒤 대조. 컨테이너를 지우고(볼륨만 남김) Blockchain DB 를 바꾼 뒤 `restore --yes` | 볼륨을 다시 붙여 차이를 보여 주고 멈춤. 볼륨·공용 DB(V27) 그대로 |
| `--cutover` 서비스 목록에 업무 서비스가 빠짐 | 「목록에 artwork-service 가 없다」로 아무것도 바꾸기 전에 멈춤 |

- 리허설 중 고친 것 두 가지:
  - 첫 전환 가드가 배포 준비보다 뒤에 있었다. 그러면 `.env` 만 바뀐 Jenkins 실행이 떠 있는 모놀리스를 MSA 설정으로 다시 만든다 → 가드를 앞으로 옮겼다.
  - 되돌릴 때 옛 모놀리스가 새 compose 정의로 떴다 → freeze 가 전환 전 정의를 보관하고 abort·restore 가 되돌린다.
- blockchain-service 가 이관한 진행 중 요청(`req-work-7`)의 영수증 확인에서 `BlockchainIdempotencyConflictException` 을 냈다.
  리허설 데이터의 payload 가 가짜(JSON·임의 해시)라서다. payload 형식 클래스 4개는 `origin/dev` 와 이 브랜치가 같다.
  실제 체인 RPC 로 진행 중 요청을 이어받는지는 운영에서 확인한다.

## 검증 스크립트
- `scripts/msa-verify/route_check.py <폴더>` — gateway 로 로컬 로그인한 뒤 app `/v3/api-docs` 의 `/api/**` 전부를 gateway 와 소유 서비스(nginx 규칙대로 identity-service 또는 app)에 보내 상태 코드를 비교한다. 마지막에 로그아웃·CSRF 없는 쓰기를 확인한다. 소유 서비스가 identity 인 경로는 identity-service 직접 응답과만 비교하므로, **기존 app 과 같은지는 따로 봐야 한다**(위 OAuth 차이가 이렇게 가려졌다)
- `scripts/msa-verify/wallet_link.py <폴더> <지갑>` — gateway 로 로컬 로그인 후 지갑을 연결한다. blockchain-service 컨테이너를 멈추고 부르면 outbox 재시도를 볼 수 있다
- `<폴더>` 는 저장소 밖에 둔다. `local-auth.env` 에 `LOCAL_AUTH_KEY=...` 한 줄

## 환경 메모 (이 PC)
- JDK: `C:\Users\sdh53\.jdks\ms-21.0.11` — Git Bash 에서는 `export JAVA_HOME=/c/Users/sdh53/.jdks/ms-21.0.11 PATH=$JAVA_HOME/bin:$PATH`
- Docker Desktop: `C:\Users\sdh53\AppData\Local\Programs\DockerDesktop\resources\bin` 이 Git Bash PATH 에 없다. 직접 붙인다
- 워크트리 없이 메인 체크아웃에서 작업한다 (결정 #1)
- 호스트 app 은 **실행한 디렉터리의 `.env`** 를 읽는다(`application-local.yml` 의 `optional:file:.env`). 어디서 띄웠는지에 따라 설정이 달라지니 비교할 때 적어 둔다
- 스택 점검 절차: `infra/.env.example` 을 저장소 밖에 복사해 로컬 전용 값(체인 RPC·listener 는 `http://127.0.0.1:1`)을 채우고 `--env-file` 로 `compose.yml` → 호스트 app(18080, `BLOCKCHAIN_REMOTE_ENABLED=true`, `IDENTITY_OUTBOX_RELAY_ENABLED=false`, `LOCAL_AUTH_KEY`) → `compose.msa.yml` 순서로 띄운다. CSRF 쿠키는 `AICC_XSRF_TOKEN`, 헤더는 `X-XSRF-TOKEN`
- 호스트 app 의 `/actuator/health` 는 RabbitMQ 가 없어 503 이다. 업무 API 는 응답한다
