# 설계 결정과 변경 근거

## 근거와 적용 범위

2026-09-07에 현재 체크아웃 및 사용자 제공 문서 두 개를 비교했다.

| 자료 | 역할 | 적용 방법 |
| --- | --- | --- |
| `arkk_latest_project_context.md` | 1차 수정 기획, 사용자 가치와 전체 기능 | Topic 중심 성장 루프와 전체 P0/P1 기준 |
| `ai_love_it_springboot_backend_plan.md` | 위 기획의 고도화, Spring 책임과 Sprint 상세 | 충돌 시 더 구체적인 후속 방향을 우선 반영 |
| 현재 저장소 문서/DBML | 기존 기술 선택과 과거 공모전 설계 | 기술 선택은 유지하고 폐기된 업무 흐름은 교체 |

첨부 파일은 요구사항의 근거 자료로 읽었다. 문서 내부의 Agent 지시나 Jira 처리 서술을 별도 실행 요청으로 취급하지 않았다. Jira 상태는 첨부의 기록이며 실시간 조회·수정하지 않았다. 사용자 요청 범위는 저장소 설계 문서 보완이다.

## 2026-09-08: 공식 서비스명 AICC

- 상태: 사용자 결정
- 결정: 공식 영문 서비스명과 코드 식별자는 `AICC`(AI Creator Crew)를 사용한다.
- 적용: Java 기본 패키지는 `com.ssafy.aicc`, Gradle 프로젝트와 애플리케이션 이름은 `aicc-backend`, 로컬 PostgreSQL database/user 예시는 `aicc`로 사용한다.
- 예외: `arkk_latest_project_context.md`, `ai_love_it_springboot_backend_plan.md`는 제공받은 원본 자료의 실제 파일명이므로 출처 식별을 위해 변경하지 않는다.

## 2026-09-09: 공통 API 계약과 Style 표현

- 상태: 사용자 결정
- 외부 업무 API는 별도 버전 segment 없이 `/api` prefix를 사용한다. `/internal`, `/actuator`, OpenAPI 문서 경로는 이 prefix와 분리한다.
- JSON 성공 응답은 `{"data": ...}` envelope를 사용하고 오류는 `{"code", "message", "traceId", "fields", "details"}` 형태로 중첩 없이 반환한다.
- Frontend는 Error Code로 사용자 문구를 선택하고 Backend message는 안전한 fallback으로만 사용한다.
- CORS는 profile별 origin allowlist로 제한하고 credential 허용 시 wildcard origin을 사용하지 않는다.
- Style은 별도 테이블이 아니라 `tags.category = 'STYLE'`인 Tag로 관리한다.

## 2026-09-14: Topic 후순위 보류

- 상태: 사용자 결정
- 결정: Topic은 기획 방향이 바뀌어 핵심 흐름에서 빠졌다. `topics` 테이블 정의는 나중에 쓸 수 있으므로 `erd.dbml`에 남기되, 이를 참조하는 FK·API·상태 머신은 구현하지 않는다.
- 영향: 평가 범위는 `topic_id`가 아니라 대표 STYLE 태그(`style_tag_id`)다. `artworks.topic_id`, `votes.topic_id`, `ranking_snapshots.topic_id`는 만들지 않는다. Topic이 되살아나면 nullable 컬럼을 ALTER로 추가하고 기존 데이터는 전부 일반 범위로 해석한다.
- 문서: `domain-policy.md`, `state-machine.md`의 Topic 절은 "후순위" 표기만 하고 내용은 보존한다. `feat/BE/artwork-gallery`가 ERD에서 `topics`를 삭제했으므로 머지 시 정의를 복원한다.

## 2026-09-14: Evaluation 설계 기준

- 상태: 설계 결정. 세부는 [Evaluation 설계](features/evaluation/README.md)
- Rating 수치 규약은 [블록체인 기술 스펙](../../03_Chain/docs/블록체인_기술_스펙.md) 4-1·4-2를 채택한다. 1/1000 단위 `bigint`, 초기 1000000, K 32000/16000(경기 20회 기준), 룩업테이블 기대승률, 0 방향 절단, 하한 0, 무승부 없음. 기존 ERD의 `decimal(12,4)`는 폐기한다. D08은 이 결정으로 종결한다.
- 시스템 아키텍처 그림의 서비스·DB 분리와 Kafka는 목표 그림이다. 현재는 단일 애플리케이션·단일 DB를 유지하고, `modules/evaluation`은 다른 모듈에 Gradle 의존성을 갖지 않으며 필요한 데이터는 포트 인터페이스로 받아 `app`이 어댑터를 구현한다. Ranking은 evaluation 안의 조회 모델이다.
- `play_sessions`를 첫 pick 시점에 영속한다(D18 승인 대기). 화면 진입·새로고침만으로 DB 행을 만들지 않는다는 2026-09-08 결정은 유지된다. 보상 멱등키와 일일 한도의 오프체인 정본이 필요하기 때문이다.
- `pairId`가 곧 1회용 token이다. 별도 token 필드를 두지 않고 DB에는 SHA-256만 저장한다.
- `user_mission_progress`는 기능목록의 TKN-02(세션 완주 보상)·TKN-03(일일 한도)으로 대체됐으므로 이 Epic에서 생성하지 않는다. D07은 Token 담당 범위로 이관한다.
- Skip 선택은 API에 두지 않는다. `votes.result`의 `SKIPPED`는 스키마에만 남긴다.
- 토큰 지급은 evaluation이 `RewardPort`로 요청만 하고 Token(Node) 담당이 소유한다.

**확정 방향**은 첨부에서 명시된 기획, **유지**는 기존 기술 결정, **설계 제안**은 이번에 보완한 검토안, **미정**은 담당자 합의가 필요한 값이다. 제안된 Enum·API·제약도 구현 완료나 팀 승인으로 해석하지 않는다.

## 2026-09-07: 공모전에서 Creator 성장 플랫폼으로 전환

| 기존 기준 | 변경 기준 | 상태 |
| --- | --- | --- |
| 기업 Contest, Submission, 기업 승인 | Topic, Artwork, USER/ADMIN; Mentor는 자격 | 확정 방향 |
| 출품 → Commit → Reveal → 상금 정산 | 등록 → AI 태깅 → A/B Vote → Rating/Ranking → 학습 | 확정 방향 |
| 지갑 연결 필수 | 로그인·작품 등록·투표에 사용자 Wallet 불필요 | 확정 방향 |
| 개별 투표 온체인·온체인 집계 | Spring/DB에서 투표·Rating·Ranking 처리 | 확정 방향 |
| Ranking Snapshot 중심 봉인 | Snapshot + Vote Batch Merkle Root 봉인 | 후속 계획의 확정 방향 |
| 리빌 보상·등수별 상금 | 누적 활동 Mission 보상·Prompt/Mentoring 대가 | 확정 방향 |
| DB Token 가정 | ERC-20 고려, Provider 경계로 분리 | 구현 방식 미정 |
| AI 분석 후순위 | 첫 Sprint Tagging Stretch, 전체 평가 루프에 포함 | 확정 방향 |

기업 프로필, 상금 예치, 커밋 해시·salt, 출품 온체인 등록 완료 조건은 현재 ERD에서 제거했다. 기존 파일은 `history/2026-09-07-before-topic-redesign/`에 보존했다. 운영 DB나 마이그레이션은 확인되지 않았으므로 데이터 전환을 수행하지 않았다.

## 유지하는 기술 결정

PostgreSQL/UTF8, UTC `timestamptz`, Flyway, JPA `ddl-auto=validate`, Docker Compose 로컬 DB, pgAdmin 4, DBML, snake_case, bigint identity PK를 유지한다. Java 21, Spring Boot 4.1.1과 Gradle Wrapper 9.7.1을 사용한다. JSONB는 외부 결과 등 유동적인 구조에만 쓰고 핵심 관계는 FK로 표현한다.

외부 로그인 식별자와 User는 분리하고 AICC JWT를 발급한다. SSAFY, Google, Kakao를 지원하며 제공자별 계정을 이메일로 자동 병합하지 않는다. Access Token은 15분, Refresh Token은 기본 1일·로그인 유지 시 14일이고 회전 방식으로 갱신한다. 로그아웃은 AICC Refresh Session과 인증 Cookie를 폐기하며 외부 제공자 세션은 종료하지 않는다. 개발 로그인은 local 전용이며 운영에서 비활성화한다.

## 2026-09-15: 현재 Backend는 모듈러 모놀리스로 운영

- 상태: 현재 구현 기준
- 결정: `identity`, `artwork`, `evaluation`, `blockchain`을 Gradle 모듈로 분리하되 `app` 하나가 모든 모듈을 조립해 하나의 Spring Boot 프로세스와 Backend 컨테이너로 실행한다. 현재는 하나의 PostgreSQL을 사용하고 Flyway migration도 `app`에서 함께 적용한다.
- 이유: 아직 팀과 기능 규모가 서비스별 독립 배포, 장애 격리와 개별 확장을 요구하지 않는다. 도메인 경계는 코드로 유지하면서 인증, 트랜잭션, 로컬 실행과 배포 복잡도를 낮출 수 있다.
- 고려한 대안:
  - 서비스별 Spring Boot와 DB를 즉시 분리하는 MSA: 독립 배포와 확장에는 유리하지만 서비스 간 인증, API·이벤트 계약, 분산 트랜잭션, 관측성과 운영 부담이 추가된다.
  - 패키지 구분만 있는 단일 Gradle 프로젝트: 가장 단순하지만 모듈 의존 방향과 도메인 경계를 강제하기 어렵다.
- 영향: 현재 시스템 아키텍처 그림의 여러 Spring Boot와 서비스별 DB는 현행 배포도가 아니라 목표 구조로 해석해야 한다. Gradle module은 독립 실행 서비스가 아니다.
- 재검토: 특정 도메인의 부하·배포 주기·장애 경계가 실제로 달라질 때 해당 모듈을 별도 애플리케이션으로 추출한다. 이때 DB 소유권, 내부 인증, 동기 API와 Kafka 이벤트 계약을 먼저 확정한다.

## 2026-09-07: 개발 단계에 맞춰 DB를 점진 확장

- 상태: 사용자 결정 — 2026-09-08 목표 ERD 표현 방식 보완
- 결정: `erd.dbml`은 핵심 기능 완료 시점의 목표 누적 구조를 보여주되, 실제 DB는 Story가 시작될 때 기능 단위의 새 Flyway migration으로 점진 확장한다.
- 이유: 전체 로드맵 27개 테이블을 한 번에 물리 스키마로 만들면 미정 정책이 DB 구조로 굳고, 사용하지 않는 관계와 상태를 함께 구현해야 한다.
- 영향: 목표 ERD에는 핵심 17개 테이블을 표시한다. Token 이후 확장 테이블은 아직 제외하며 실제 생성 단계와 예상 migration은 `database/migration-plan.md`에서 관리한다.
- 재검토: 다음 단계 착수 전 해당 정책과 외부 계약을 확인한다. 이미 적용된 migration은 수정하지 않는다.

## 2026-09-07: Artwork가 Presigned Upload 상태를 직접 관리

- 상태: 사용자 결정
- 결정: 별도 `upload_assets`를 두지 않는다. 등록 준비 시 `UPLOAD_PENDING` Artwork와 전용 S3 object key를 먼저 만들고, 브라우저가 Presigned URL로 S3에 직접 업로드한다. 완료 요청에서 백엔드가 S3 객체를 확인한 후 `ACTIVE`로 전환한다.
- 이유: 현재는 작품당 이미지 한 장이고 업로드가 Artwork 등록에만 사용되므로 별도 범용 업로드 테이블의 상태와 API가 불필요한 복잡도를 만든다.
- 영향: 이미지 객체 키·MIME·크기·해상도·hash·만료·완료 시각을 Artwork가 가진다. 만료된 미완성 Artwork와 S3 객체를 정리해야 한다.
- 재검토: 작품당 여러 이미지, 원본/썸네일 별도 관리, Mentoring 첨부 등 공용 파일 기능이 필요해지면 `artwork_assets` 또는 범용 Asset 모델을 새 migration으로 분리한다.

## 2026-09-15: private MinIO와 Presigned URL 사용

- 상태: 구현 완료
- 결정: Artwork bucket은 private으로 유지한다. Backend가 인증·공개 상태·소유권을 판단한 뒤 업로드에는 Presigned PUT, 화면 표시와 다운로드에는 Presigned GET URL을 발급한다. 브라우저는 이미지 byte를 Backend가 아니라 MinIO와 직접 주고받는다.
- 이유: bucket을 public으로 만들면 object key를 아는 사용자가 접근 정책을 우회할 수 있다. 반대로 Backend가 모든 이미지 byte를 proxy하면 애플리케이션 서버의 네트워크와 메모리 부하가 커진다. 만료되는 Presigned URL은 접근 정책과 직접 전송을 함께 만족한다.
- 고려한 대안:
  - public bucket 또는 public CDN URL: 조회가 단순하지만 원본 공개 범위 제어와 비공개 전환이 어렵다.
  - Backend media proxy: 세밀한 접근 제어가 가능하지만 이미지 트래픽이 Backend를 통과한다.
  - CDN + signed URL/cookie: 운영 트래픽에는 유리하지만 현재 로컬 MVP에 별도 CDN 운영 복잡도를 추가한다.
- 영향: API 응답 URL은 영구 식별자가 아니며 만료 후 다시 조회해야 한다. 내부 object key는 공개 DTO로 반환하지 않는다. MinIO에는 원본을 저장하고 DB에는 소유권·상태·메타데이터와 object key를 저장한다.
- 재검토: 이미지 트래픽 증가, 전 세계 배포 또는 캐시 적중률 요구가 생기면 CDN signed URL을 도입한다.

## 2026-09-15: 현재 `thumbUrl`은 원본 객체를 가리킨다

- 상태: MVP 구현 결정
- 결정: 갤러리 계약에는 `thumbUrl`을 제공하지만 현재는 별도 thumbnail 파일을 만들지 않고 업로드 원본 객체의 Presigned GET URL을 반환한다.
- 이유: thumbnail 생성에는 resize worker, object variant 규칙, 재처리와 실패 상태가 필요하다. 우선 갤러리·상세·업로드의 사용자 흐름을 완성하고 실제 성능 요구를 확인한다.
- 고려한 대안:
  - 업로드 완료 요청 안에서 동기 resize: 단순하지만 완료 응답이 느려지고 큰 이미지 처리 실패가 업로드 전체를 막는다.
  - 비동기 worker 또는 Storage event resize: 확장성이 좋지만 Queue와 작업 상태 관리가 필요하다.
  - 브라우저 CSS 축소: 현재 방식과 같으며 전송 byte를 줄이지 못한다.
- 영향: 고해상도 이미지가 많아지면 갤러리 로딩 시간과 네트워크 사용량이 증가한다.
- 재검토: 실제 갤러리 성능 측정 후 thumbnail·medium variant를 비동기로 생성하고, 준비 전 fallback 정책을 정의한다.

## 2026-09-15: 원본 다운로드는 Backend redirect로 제공

- 상태: 구현 완료
- 결정: `GET /api/works/{workId}/download`에서 공개 가능 여부를 확인하고, 원본 파일명과 `Content-Disposition: attachment`가 포함된 Presigned GET URL로 `302` redirect한다.
- 이유: Frontend가 Storage object key를 알 필요가 없고 Backend가 다운로드 정책을 판단할 수 있으며, 파일 byte는 MinIO가 직접 전송한다.
- 고려한 대안:
  - API JSON으로 URL 반환: Frontend 처리는 명시적이지만 URL을 다시 열어야 하고 일반 링크 다운로드가 복잡해진다.
  - Backend streaming: 응답 제어는 쉽지만 큰 파일 트래픽이 Backend를 통과한다.
- 영향: 브라우저의 일반 링크 이동으로 동작하므로 로컬 확인 화면의 `fetch` 진단 로그에는 자동으로 남지 않는다. 실제 파일 저장 또는 Network 탭에서 확인한다.

## 2026-09-15: 작품 목록에는 표시용 요약 정보를 포함

- 상태: 사용자 결정·구현 완료
- 결정: `GalleryWorkResponse`에 `title`과 창작자의 `userId`, `nickname`을 포함한다. 상세 응답은 창작자의 `profileImage`, `isMentor`까지 포함한다. 별도 상세 호출 없이 갤러리 카드를 그릴 수 있게 한다.
- 이유: 목록 카드마다 상세 API를 추가 호출하면 N+1 HTTP 요청이 발생하고 초기 화면 표시가 늦어진다.
- 고려한 대안:
  - 목록에는 ID와 이미지만 반환하고 카드별 상세 호출: 목록 응답은 작지만 요청 수가 작품 수만큼 증가한다.
  - 창작자 전체 프로필 포함: 추가 요청은 줄지만 목록에 필요 없는 정보와 변경 가능성이 큰 계약이 섞인다.
- 영향: 목록은 화면에 필요한 최소 요약만 제공하며 Prompt, 내부 object key, Rating 이력 같은 상세·내부 정보는 제외한다.

## 2026-09-15: Rating 미구현 값을 최신순으로 위장하지 않는다

- 상태: 후속 연동 결정
- 결정: Vote/Evaluation/Rating 구현 전에는 `rating`, `winRate`, `styleRank`를 `null`, `matchCount`를 `0`으로 반환한다. `sort=rating`을 최신순 결과로 조용히 대체하지 않는다.
- 이유: 존재하지 않는 평가 데이터를 임의 값으로 채우거나 다른 정렬로 대체하면 Frontend와 사용자에게 잘못된 의미를 전달한다.
- 고려한 대안:
  - 초기 Rating 상수를 Artwork 생성과 동시에 저장: Rating 도메인 정책과 테이블 소유권이 확정되기 전에 데이터 의미가 굳는다.
  - 최신순 fallback: API는 성공하지만 사용자가 요청한 순서와 실제 결과가 달라진다.
- 영향: S15P21A302-176은 최신순 갤러리·상세 범위로 완료하고 Rating 관련 항목은 Evaluation/Rating 이슈 이후 연결한다.

## 구현 전 결정 목록

| ID | 결정할 내용 | 담당 | 결정 시점 / 현재 제안 |
| --- | --- | --- | --- |
| D01 | Java, Spring Boot, DB 버전 | BE·Infra | 기반 생성 전 |
| D02 | 소셜 제공자, JWT 수명·갱신·로그아웃 | BE·FE | 결정·구현 완료; 세부 계약은 `api-specification.md` |
| D02-1 | 최초 관리자 부여와 운영 관리 방식 | BE·Infra | 관리자 기능 구현 전 |
| D03 | Topic 생성 주체, 등록/투표 기간 겹침 | 기획·BE | Topic 구현 전; 관리자 생성, 독립 기간 제안 |
| D04 | 파일 크기·형식·해상도, Storage, 썸네일 | BE·Infra·FE | 업로드 구현 전 |
| D05 | Tag 스키마, 장애 시 투표 풀 진입 | AI·BE | Tagging 전; 성공한 작품만 진입 제안 |
| D06 | 자기 작품, Pair 재노출·만료, 태그 유사도, 신규 노출 | 기획·BE | 결정: 본인 제외(VOT-07), 세션 내 중복 금지(VOT-08), 가중 추첨(VOT-04), 격차 분포 7/2/1; 수치는 D15 |
| D07 | 일일 유효 투표 목표·보상량·지급 한도 | 기획·Token | TKN-02/03으로 대체. Token 담당 범위로 이관 |
| D08 | Rating 알고리즘·초기값·정밀도, 최소 표수·동점·상위 % | 기획·BE | 결정 완료: 체인 스펙 4-1·4-2 채택. `features/evaluation/README.md` 6절 |
| D15 | Pair 정책 수치: 최소 작품 수, 세션 TTL, TOP 구간, RECENT 기간, 가중 상수 | 기획·BE | 임시 8장·6시간·상위 30%·30일·+10 |
| D16 | 보상 경계: `RewardPort` 계약, `reward_claim_id` 공용 시퀀스, finish 임시 응답 | BE·Token·Blockchain | no-op 어댑터, 시퀀스 공유, `tokensEarned 0` + `REWARD_NOT_CONNECTED` |
| D17 | 시즌 개폐 주체·주기, 게임 출제에 CREATED Snapshot 허용 | 기획·BE | 스타일별 4주 스케줄러 + 관리자 수동 마감, 데모 기간 허용 제안 |
| D18 | `play_sessions` 첫 pick 시점 영속 | BE | 승인 대기 |
| D19 | 대표 스타일 변경을 첫 경기 후 금지 | BE(artwork) | 요청 |
| D20 | Identity Service 전환기 DB 공유와 분리 시점 | BE·Infra | 공유 + 테이블 권한 제한, 분리는 JOIN read model 전환 뒤 제안. `features/identity/msa-identity-service.md` §4 |
| D21 | 멘토 컬럼(`is_mentor`, `mentor_*`)의 서비스 소유권 | 기획·BE | Mentoring 소유, 자격 판정 입력은 Evaluation 이벤트 제안. MSA 설계 §10의 Mentoring 소유권과 함께 결정 |
| D22 | 서비스 간 이벤트 전달 방식 | BE | 결정(2026-09-23): outbox → HTTP relay → inbox를 공통으로 쓴다. envelope는 JSON 계약만 공유하고 공통 record는 두 번째 사용처에서 만든다 |
| D09 | ERC-20 또는 DB, 잔액 정본, 가스·지갑·토큰 단위 | 기획·Blockchain·BE | Token 전; 어느 Provider도 운영 기본값으로 확정하지 않음 |
| D10 | Prompt/답변 가격·분배·환불·재열람 | 기획·BE | 학습 거래 전; 동일 작품 재구매 방지 제안 |
| D11 | Batch 크기·주기, Leaf·Hash·Snapshot 직렬화, Chain·컨펌 | Blockchain·BE | 봉인 연동 전; 공동 테스트 벡터 필수 |
| D12 | Mentor 평균 Rating·최소 비교 수·승인·채택 정책 | 기획·BE | Mentoring 전 |
| D13 | 공개 Portfolio·탈퇴·원본/증거 보존·신고 | 기획·BE | 공개/삭제 기능 전 |
| D14 | 평가 시작 후 Artwork 원본·Prompt 수정 허용 여부 | 기획·BE | 원본 교체 금지, 수정본은 새 Artwork 제안 |

## 2026-09-07: Artwork와 Topic 참가를 분리

- 상태: 폐기 — 아래 nullable `artworks.topic_id` 결정으로 대체
- 결정: Artwork는 Topic 없이 업로드할 수 있는 Creator 소유 작품이다. TopicEntry가 Artwork와 Topic을 연결하며 하나의 Artwork는 여러 Topic에 참여할 수 있다.
- 이유: 일반 작품 등록이 기본 흐름이고 Topic 참여는 선택적인 평가 이벤트다. Portfolio도 Topic 참여 여부와 무관하게 작품을 담을 수 있어야 한다.
- 영향: `artworks.topic_id`를 제거하고 `topic_entries`를 추가한다. Vote Pair, Rating과 Ranking은 Artwork가 아니라 TopicEntry를 평가 단위로 참조한다. Topic 화면의 새 작품 업로드는 Artwork와 `PENDING_UPLOAD` Entry를 함께 만든다.

## 2026-09-07: nullable Artwork Topic FK로 단순화

- 상태: 사용자 결정
- 결정: `topic_entries`를 제거하고 `artworks.topic_id`를 nullable FK로 둔다. null이면 일반 작품이고 값이 있으면 해당 Topic 참가 작품이다. 하나의 Artwork는 최대 한 Topic에 참가한다.
- 이유: 현재 MVP에는 다중 Topic 참가와 별도 참가 생명주기가 필요하지 않아 연결 테이블이 불필요한 복잡도를 만든다.
- 영향: 일반 업로드는 `topic_id = null`, Topic 직접 업로드는 생성 시 `topic_id`를 설정한다. Vote·Rating·Ranking은 Artwork를 참조한다.
- 제약: 기존 일반 작품의 Topic 참가 API는 제공하지 않는다. `topic_id`는 Artwork 생성 이후 변경하거나 해제할 수 없다.
- 재검토: 다중 Topic 참가, 과거 참가 이력, Topic별 철회나 Topic별 Rating이 필요해지면 `topic_entries`로 분리한다.

## 2026-09-07: Negative Prompt 제외

- 상태: 사용자 결정
- 결정: `artwork_generation_metadata.negative_prompt`를 현재 스키마에서 제외한다.
- 이유: MVP 입력 항목으로 사용하지 않고 모든 이미지 생성 모델이 별도 Negative Prompt를 지원하지 않는다.
- 재검토: 실제 지원 모델과 UI에서 독립 입력 항목이 필요해질 때 새 migration으로 추가한다.

## 2026-09-08: 자유 투표와 Redis Pair

- 상태: 사용자 결정
- 결정: `vote_sessions`와 영구 `vote_pairs` 테이블을 두지 않는다. 논리적 Vote Session과 투표 화면의 미완료 Pair는 Redis TTL로 관리하고, 실제 제출된 결과만 `votes`에 저장한다. Session은 여러 선발급 Pair와 진행 수를 묶는 임시 상태일 뿐 영구 투표 원장이 아니다.
- 이유: 사용자는 정해진 횟수의 Session에 들어가는 것이 아니라 원하는 만큼 연속 투표한다. 화면 진입·새로고침만으로 DB 행이 쌓이는 것도 방지해야 한다.
- 영향: 새로고침에는 같은 Pair를 반환한다. 제출 시 Pair token/hash로 후보·소유자·만료를 검증하고 실제 Vote를 DB에 즉시 저장한 뒤 한 번만 소비한다. Session 완료는 멱등 처리해 보상을 중복 지급하지 않는다. Redis 유실 시 미완료 Session/Pair만 사라지며 영구 투표 기록은 손상되지 않는다.

## 2026-09-08: Mission 진행도 지연 생성

- 상태: 사용자 결정
- 결정: 일일 투표 보상은 `user_mission_progress`로 관리하며, 모든 사용자 행을 매일 미리 만들지 않는다. 사용자의 해당 기간 첫 유효 투표에서 `(user_id, mission_code, period_date)` 행을 생성한다.
- 이유: 미접속 사용자의 빈 진행도 행을 방지하고 자유 투표와 보상 기준을 분리한다.
- 영향: 목표 횟수 이후에도 투표할 수 있다. 완료와 보상 지급은 한 번만 처리하며 Unique 제약과 행 잠금/원자적 증가로 동시 요청을 보호한다.

## 2026-09-08: 현재 Rating과 이력을 분리

- 상태: 설계 결정
- 결정: `artwork_ratings`는 자주 갱신되는 현재값, `rating_history`는 Vote별 적용 결과를 보존한다. Topic 작품은 반드시 신규 등록되므로 일반·Topic 모두 동일 초기값에서 시작하고 작품당 Rating 행 하나만 둔다.
- 이유: 거의 변하지 않는 Artwork 메타데이터와 고빈도 갱신·잠금 대상을 분리하고, 알고리즘 변경·재처리·변화 그래프를 원본 Vote와 독립적으로 검증하기 위해서다.

## 2026-09-08: Vote Batch 회원 관계를 Votes에 저장

- 상태: 설계 결정
- 결정: 한 Vote는 최대 한 Batch에만 포함되므로 `vote_batch_items`를 두지 않고 `votes.vote_batch_id`, `leaf_index`, `leaf_hash`로 회원 관계를 저장한다.
- 재검토: 같은 Vote를 서로 다른 체인이나 스키마의 여러 Batch에 포함해야 하면 연결 테이블을 추가한다. 재전송과 다중 트랜잭션은 Batch 회원 관계가 아니라 Blockchain Attempt 이력으로 관리한다.

## 2026-09-08: Blockchain Request와 Attempt 분리

- 상태: 설계 결정
- 결정: `blockchain_requests`는 한 번의 논리적 봉인 의도와 최종 상태를, `blockchain_transaction_attempts`는 재시도·replacement를 포함한 실제 전송 이력을 가진다. 성공 시 Request의 `final_attempt_id`가 최종 Attempt를 가리킨다.
- 이유: 하나의 payload를 기록하려는 요청에도 타임아웃, nonce 충돌, 가스 조정으로 여러 tx hash가 생길 수 있다. 요청 결과 조회와 모든 전송 감사 이력은 생명주기가 다르다.

## 2026-09-21: AI를 끈 환경에서는 업로드 완료가 곧장 공개한다

- 상태: 구현 결정
- 결정: `aicc.ai.enabled=false`면 `upload-complete`가 AI Job을 만들되 즉시 `SUCCEEDED`로 닫고 작품을 `ACTIVE`로 보낸다. 그때 `tagger_model`·`moderator_model`은 `disabled`이고 `response_payload`는 `{"skipped":true}`다.
- 이유: Job을 넣는 쪽은 스위치와 무관하게 늘 돌고 꺼내는 쪽(`AiAnalysisWorker`)만 `@ConditionalOnProperty`다. 분기가 없으면 작품이 `ANALYSIS_PENDING`에 영구히 갇히고, 갤러리·투표·랭킹이 모두 `status = 'ACTIVE'`를 보므로 아무 데도 나오지 않는다.
- 영향: 이 경로는 ML 없이 도는 **로컬·데모용**이다. 유해 검사를 하지 않으므로 운영 기본값으로 쓰지 않는다. 대표 화풍이 `TagSource.USER`로 남아 WorkRegistry 온체인 등록 후보가 되지 않는다 — 사용자가 스스로 선언한 화풍을 체인에 기록할 수 없기 때문이다.
- 대안 기각: Job을 아예 만들지 않는 안은 `GET /api/works/{id}/analysis`를 404로 만든다.

## 2026-09-21: 온체인 등록의 moderation 게이트를 OR로 넓힌다

- 상태: 구현 결정
- 결정: WorkRegistry 등록 조건의 유해 판정 항목을 「모델이 `ok/allow`」 **또는** 「`artwork_review_decisions.approved = true`」로 바꾼다.
- 이유: 배포 기본값 `TAG_ENGINE=clip`에는 유해 판정기가 없어 ML이 늘 `failed/review`를 돌려준다. 모델 판정만 조건으로 두면 관리자가 승인해 `ACTIVE`가 된 작품도 영영 등록되지 않는다 — 사람이 승인한 것은 작품이지 잡이 아니라서 잡의 moderation 칸은 그대로 남는다.
- 대안 기각: 승인 시 잡의 moderation 칸을 `ok/allow`로 덮어쓰는 안. 모델이 실제로 무엇을 말했는지가 사라져 「모델이 통과시킨 것인가 사람이 통과시킨 것인가」를 나중에 물을 수 없다.
- 영향: `tagging_status = ok`, `mock_result = false`, 대표 STYLE `source = AI`는 그대로 요구한다. 온체인에 올라가는 `styleId`는 실제 모델 결과여야 한다.

## 2026-09-21: 화면용 이미지 파생본을 두고 형식은 JPEG로 한다

- 상태: 구현 결정
- 결정: 업로드 완료 시 원본에서 긴 변 512px·1024px JPEG 두 장을 만들어 저장소에 올리고 objectKey를 `artworks`에 둔다(V20). 화면은 원본이 아니라 파생본을 받고, 원본은 다운로드 endpoint에서만 나간다.
- 이유: 모든 화면이 원본 Presigned GET 하나를 쓰고 있었다. 업로드 상한 10MB × 갤러리 한 쪽 20장이면 최악의 경우 200MB다. 투표는 한 세션 20쌍, 곧 40장이라 더 나쁘다. `loading="lazy"`는 시작을 미룰 뿐 스크롤하면 다 받는다.
- 형식: WebP가 아니라 **JPEG**다. JDK `ImageIO`에 WebP writer가 없어 네이티브 라이브러리를 배포 이미지에 넣어야 하는데, 줄어드는 양의 대부분은 형식이 아니라 크기에서 온다. 저장하는 것이 objectKey라 나중에 바꿔도 컬럼은 그대로다.
- 영향: 파생 생성 실패는 업로드를 막지 않는다. 컬럼이 nullable이고 조회가 `COALESCE(파생본, 원본)`이라 V20 이전 작품도 끊기지 않는다. WebP 업로드는 reader도 없어 파생본이 생기지 않고 원본으로 떨어진다.
- 실측(2026-09-21, 잡음 2048² 최악 입력): 썸네일 184KB · 중간본 743KB. 실제 작품은 이보다 훨씬 작다.

## 2026-09-21: 게임 보상은 세션 보상 서비스를 확장하지 않고 따로 둔다

- 상태: 구현 결정
- 결정: 안목 게임 보상에 `GameRewardService.request(claimId, walletAddress, amountTokens)`를 새로 연다. 요청받은 대로 `SessionRewardService`에 금액 인자를 더하지 않는다.
- 이유: 둘은 오프체인에서만 비슷하다. 체인에서는 `claimSessionReward`와 `claimGameReward`로 다른 함수이고, listener 경로도 `/ops/reward/session-claim`과 `/ops/reward/game`으로 갈린다. 세션은 단가를 컨트랙트가 정하고(쌍당 2 T) 게임은 난이도별 2·5·9 T를 오프체인에서 계산해 넘긴다.
- 결정적인 근거: 한 서비스에 금액을 얹으면 `SESSION_REWARD`의 canonical payload 모양이 바뀐다. 이미 DB에 쌓인 요청의 payload hash가 전부 어긋난다.
- 영향: 금액을 canonical payload(`GAME_REWARD|v1|claimId|주소|금액`)에 포함한다. 같은 세트를 다른 금액으로 재요청하면 멱등 통과가 아니라 충돌로 드러난다. `claimId`는 세션과 같은 `reward_claim_id_seq`를 쓴다 — 컨트랙트가 두 종류의 키 공간을 공유하기 때문이다.

## 2026-09-23: Identity Service는 순수 Identity API부터 옮긴다

- 상태: 사용자 결정
- 결정: 로그인·토큰·`/api/users/me`·닉네임·ID/PW 계정만 identity-service로 옮긴다. 작품·투표·Rating을 조립하는 프로필·설정·공개 프로필과 토큰 내역은 데이터를 줄 서비스가 생길 때까지 `app`에 남긴다.
- 이유: Artwork·Evaluation 서비스가 아직 빈 골격이라 조립에 필요한 조회 API가 없다. MSA 설계의 "전환 중에도 모놀리스를 실행한다" 원칙과 맞다.
- 영향: Gateway에 `app` 기본 경로가 필요하다. 전환기 DB는 공유한다(D20). 상세는 `features/identity/msa-identity-service.md`.

## 2026-09-23: `users` JOIN 제거는 소비 서비스 단계에서 한다

- 상태: 사용자 결정
- 결정: Identity 추출 단계는 read model이 구독할 이벤트와 조회 API를 제공한다. 11개 파일의 `users` JOIN 제거는 각 소비 서비스(Artwork·Evaluation·Mentoring·관리자·리포트)의 추출 단계에서 한다.
- 이유: MSA 설계 §9의 단계 2 완료 조건과 단계 3 본문이 서로 다르게 적혀 있다. 이번에 모두 없애려면 아직 빈 골격인 서비스의 코드를 함께 고쳐야 한다.
- 영향: 병합 뒤 MSA 설계 §9 단계 2 완료 조건의 수정을 제안한다(`msa-identity-service.md` §3.3).

## 2026-09-23: Identity 웹 계층을 `modules/identity`로 옮긴다

- 상태: 사용자 결정
- 결정: OAuth·인증 컨트롤러와 제공자 어댑터를 `app`에서 `modules/identity`로 옮겨 전환기 동안 `app`과 identity-service가 함께 쓴다.
- 영향: `modules/identity`에 Spring Web 의존성이 생긴다. `app`에서 Identity를 걷어낼 때 identity-service로 옮긴다.

## 2026-09-23: Access Token은 ES256, Refresh Token은 Identity 전용 HS256

- 상태: 사용자 결정, 구현 완료(커밋 5b). 전환은 설정 플래그 세 단계다(`msa-identity-service.md` §5.2)
- 결정: 다른 서비스가 검증하는 Access Token만 ES256 공개키 검증으로 바꾼다. Identity만 읽는 Refresh Token은 기존 HS256 비밀키를 유지한다.
- 이유: Refresh Token까지 바꾸면 로그인 유지(최대 14일) 사용자가 전부 로그아웃된다. Refresh Token은 Identity 밖으로 나가지 않으므로 대칭키 배포 문제가 없다.
- 영향: 검증기가 먼저 두 형식을 받고, 그 뒤 발급 형식을 바꾸고, 15분 뒤 HS256 Access Token 수용을 끄는 순서를 지켜야 한다. 어기면 401 루프가 생긴다.

## 2026-09-23: 토큰 갱신은 DB 계정 상태를 다시 본다

- 상태: 구현 결정
- 결정: Refresh 회전마다 DB의 사용자를 다시 읽는다. 정지·탈퇴했거나 사라진 사용자는 그 세션을 폐기하고 거절한다. 새 토큰은 DB의 현재 역할·상태로 만든다.
- 이유: 전에는 옛 Refresh Token의 클레임으로 새 토큰을 만들어, 정지된 사용자도 갱신만 계속하면 기한 없이 로그인이 유지됐다.
- 하지 않은 것: 사용자별 세션 일괄 폐기. 정지 순간 세션을 모두 지워도 이미 나간 Access Token이 만료까지 유효해 끊기는 시점이 앞당겨지지 않는다. 다음 갱신(최대 15분 뒤)에 끊기고 그때 세션도 지워진다.
- 영향: 토큰은 있는데 DB에 사용자가 없으면 갱신이 거절된다.

## 2026-09-23: 제재 기록은 Admin 소유, 가입 보상은 wallet-linked outbox로

- 상태: 설계 결정 (Identity·Blockchain 두 전환 흐름 합의)
- 결정: `user_sanctions`는 Admin 소유이고 전환기에는 `app`에 둔다. `/internal/v1/users/{id}`와 `/status`만 Identity 소유다. 계정 정지·복구는 Admin이 Identity의 상태 변경 계약을 부른다.
- 결정: 지갑 연결 가입 보상은 Identity가 지갑 연결과 같은 트랜잭션으로 `identity.wallet-linked.v1`을 outbox에 쓰고, relay가 기존 멱등 `POST /internal/v1/rewards/signup`을 부른다. 2xx는 요청 저장 완료(체인 지급 확정과 다르다), 400·409는 재시도하지 않고 별도 오류 상태와 알림을 둔다.
- 이유: 지금은 원격 호출 실패를 로그만 남겨, 요청이 닿지 않으면 가입 보상이 영구히 사라진다.
- 상세: `features/identity/msa-identity-service.md` §6.3.

상태 머신/ERD는 위 제안을 구체화한 초안이다. 미정 정책을 상수나 운영 기본값으로 고정하지 않는다. 블록체인 사용이 프로젝트 필수이므로 개발 순서상 후반에 배치하더라도 **최종 데모 완료선에는 실제 봉인과 검증을 포함**하도록 계획한다. 해당 완료선은 이번 설계의 제안이다.
