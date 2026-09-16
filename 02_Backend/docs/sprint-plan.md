# Spring Boot 작업 계획과 완료 조건

Jira 번호·Epic·Sprint 정보는 사용자 첨부 `ai_love_it_springboot_backend_plan.md`의 기록이다. 실시간 Jira 확인 또는 수정 결과가 아니다. 현재 저장소에는 S15P21A302-174 공통 기반과 S15P21A302-175 사용자·JWT·SSAFY/Google/Kakao OAuth 인증이 구현됐다. Topic부터의 업무 기능은 구현 예정으로 관리한다. 상세 상태는 [전체 API 명세](api-specification.md), 완료 증거는 [검증 기록](verification/README.md)을 따른다.

## 첫 Sprint: 로그인 → Topic → Artwork

대상 기록: **S15P21A3 1 스프린트 2 / ID 55488**. 필수 168·174·175·176·177, Stretch 178. 전체 P0와 달리 첫 Sprint에는 Vote/Token/Wallet을 넣지 않는다.

| Story / Epic 기록 | 사용자 가치와 BE 작업 | 의존성 | 검증 가능한 완료 조건 |
| --- | --- | --- | --- |
| S15P21A302-168 / -2 | 최신 Domain/ERD; User, Topic, nullable Topic의 Artwork, Metadata, Tag 관계 및 확장 경계 | D03/D14 검토 | DBML·정책·상태 용어 일치, PK/FK/Unique/삭제/시간 정책 리뷰; 현재 문서 보완은 초안 산출물이며 Jira 완료 처리 아님 |
| S15P21A302-174 / -2 | 공통 패키지, DB/JPA/Flyway, 오류·응답·검증, 보안 기반, OpenAPI, profile | D01 | 새 DB migration 후 Controller→Service→Repository 조회 성공; 재기동 중복 migration 없음; Swagger에서 실제 API 확인 |
| S15P21A302-175 / -41 | 로그인하여 등록 가능; 소셜 인증·최초/기존 User·내 정보 수정·API 보호 | 174, D02 | 신규/기존/동시 로그인 중복 방지, 미인증 401·권한 403, 운영 local 로그인 미등록; Wallet/Token 제외 |
| S15P21A302-176 / -47 | 등록할 Topic 탐색; 목록·검색·상태 필터·상세·작품 수·페이지 | 168/174, D03 | 빈 목록, 없는 ID, 마감 경계, 안정 정렬·페이지 동작; 데모 Topic seed 또는 최소 관리자 생성 |
| S15P21A302-177 / -59 | 일반 Artwork 업로드 및 Topic에서 `topic_id`가 설정된 Artwork 등록, Presigned URL·완료 검증·조회 | 175/176, D04 | 일반 업로드와 Topic 직접 등록 모두 성공, 완료 시 ACTIVE, 타인 요청·S3 불일치·마감 거부, 만료 Artwork/객체 정리, 공개 응답 Prompt 제외 |
| S15P21A302-178 / -59 | AI 태그를 작품에 표시; Client/DTO/Job·재시도·Tag 저장 | 177, D05, AI 계약 | Mock 성공/timeout/실패/중복·오래된 응답 검증; 실패해도 작품 유지; 실제 AI 연동 성공은 별도 확인 — Stretch |

첨부의 -47 Epic 이름은 `EPIC-02 라운드 탐색`, -59는 `EPIC-04 AI 이미지 출품`이다. 최신 용어로 각각 Topic 관리 및 탐색, 작품 등록 및 AI Tagging으로 정리할 것을 제안하지만 이 작업에서 Jira 이름은 변경하지 않았다.

첨부의 중복 매핑: 169→174, 170→175, 171→176, 172→177, 173→178. 작업 목록에는 정본만 사용한다.

구현 순서: 168 → 174 → 175/176 → 177 → 178. 인증과 Topic 작업은 공통 기반 뒤 각각 진행할 수 있다. Storage 계약은 177 착수 전에 확보한다. 문서상 인터페이스만으로 실제 소셜·Storage·AI 연동 완료를 판정하지 않는다.

## 다음 Sprint: 평가 흐름 (Jira 번호 배정 전, 브랜치 `feat/BE/Evaluation`)

설계 정본은 [Evaluation 설계](features/evaluation/README.md)다. Topic은 후순위로 보류됐고 평가 범위는 대표 STYLE이다. 아래 순서는 그 문서 9절의 커밋 계획을 Story 단위로 묶은 것이다.

| Story 제안 | BE 작업 | 의존성 | 완료 조건 |
| --- | --- | --- | --- |
| Rating 계산기 | 정수 Elo `RatingCalculator`, 룩업테이블, 골든 픽스처 | 없음 | 체인 스펙 실측 예시 일치, 골든 결과 바이트 단위 동일, 절단·clamp·티어 경계 테스트 |
| Redis Play Session | 세션·Pair 저장소, Lua 1회 소비, 가중·격차 추첨기 | Redis | 새로고침에 같은 Pair, 소비 1회, 다른 세션 Pair 거부, 본인·중복 제외 |
| 평가 DB 기반 | V6~V7 migration, Entity, ERD·migration-plan 반영 | `artwork-gallery` 머지 | 빈 DB V1→V7 적용, FK·CHECK·unique 위반 거부 |
| 투표 제출·Rating 갱신 | pick 트랜잭션, 후보 쿼리 어댑터 | DB 기반 | 같은 pairId 멱등, 다른 선택 409, 동시 pick 누락 없음, History 2행 |
| 투표 세션 API | availability·start·next·pick·finish·demo·today | 위 전체 | 블라인드 DTO 검증, 완료 세션 409, 후보 부족 409 details, 미투표 시 DB 행 없음 |
| Rating·랭킹 조회 | 작품·창작자·내 랭킹, 작품 Rating | DB 기반 | 10회 미만 null, 20회 미만 제외, 상위 3작 평균, cursor 안정 |
| 시즌 Snapshot | V9, 스타일별 마감, 시즌 조회 API | 조회 | cutoff 이후 표 제외, 자격 미달 rank null, 재실행 시 새 version |
| 안목 게임 | V10, 출제·채점·완료 API | Snapshot | 확정 Snapshot에서만 출제, PROMPT는 PUBLIC만, finish 멱등 |

토큰 지급은 `RewardPort`로 요청 경계만 만들고 실제 mint는 Token 담당 범위다. 미결 수치(D15~D19)는 `decisions.md`의 임시값으로 진행하고 확정 시 설정값만 바꾼다.

## 전체 개발 단계

| 단계 | 범위 | 종료 기준 / 담당 협업 |
| --- | --- | --- |
| 1 기반 | 인증·Topic·Artwork, Tagging Stretch | 첫 Sprint 데모; AI·Infra 계약 |
| 2 평가 | Redis Pair·Vote·Rating·Ranking·Mission 진행 | 자유 평가 흐름 end-to-end |
| 3 학습 재화 | Provider·거래 이력·Mission 보상·Prompt 구매·Creator 이전·신고/환불 | 중복 지급/이중 소비 없음, 확정 후 권한 부여; Blockchain 협업 |
| 4 사람 Mentoring | 질문·답변·자격·채택·유료 열람 | 질문 소유권·답변 자격·결제 권한 검증; 전체 P0 루프 |
| 5 Profile/Portfolio | 작품·성적·활동 통합 | 공개 범위와 잠정/최종 성적 구분 |
| 6 봉인 | Vote Batch·Snapshot·상태 Sync·검증 | 실제 체인 Root/hash 기록 및 원본 검증, 재시도/변조 검출 |
| P1 확장 | Game·AI Mentoring·Studio·Guide·고급 분석 | P0 완료 후 범위 확정 |

블록체인은 후반 구현이어도 D11 인터페이스 합의·테스트 벡터 작업은 2단계부터 진행한다. 프로젝트의 블록체인 필수 조건을 위해 최종 데모에 6단계의 실연동 성공을 포함하는 안이다. ERC-20 선택과 봉인 기능은 서로 독립된 결정이다.

## 첫 Sprint 시연 체크

소셜 로그인 → Topic 목록/상세 → `UPLOAD_PENDING` Artwork·생성 정보 저장과 Presigned URL 발급 → 브라우저에서 S3 직접 업로드 → 완료 검증 후 `ACTIVE` → 상세/내 작품 조회가 실제 환경에서 이어져야 한다. 잘못된 파일·다른 사용자의 완료 요청·마감 요청을 거부하고 공개 응답에 Prompt 원문이 없어야 한다. Tagging은 성공 시 추가 시연하고 실패 시 등록 결과를 유지한다.
