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

상태 머신/ERD는 위 제안을 구체화한 초안이다. 미정 정책을 상수나 운영 기본값으로 고정하지 않는다. 블록체인 사용이 프로젝트 필수이므로 개발 순서상 후반에 배치하더라도 **최종 데모 완료선에는 실제 봉인과 검증을 포함**하도록 계획한다. 해당 완료선은 이번 설계의 제안이다.
