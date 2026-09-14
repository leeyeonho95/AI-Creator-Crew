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

## 다음 Sprint: 평가 흐름 (새 Jira 번호 미부여)

| Story 제안 | BE 작업 | 완료 조건 |
| --- | --- | --- |
| Redis Pair | 일반/Topic·Tag 후보, 사용자별 TTL, 새로고침 재사용 | 미투표 DB 행 없음, 같은 Pair 반환, 만료·위조 token 거부, blind DTO |
| A/B Vote | Pair token 1회 소비, 선택·멱등 저장 | 실제 제출에만 Vote 생성, 같은 요청 재전송 결과 동일, 마감 동시 요청 차단 |
| Rating | Calculator·양쪽 잠금·History·버전 | 사전 합의된 입력/기대 점수 벡터, 동시 갱신 누락 없음, 저장 순서 재계산 일치 |
| Ranking | Topic별 조회·자격·동점·Snapshot | Rating과 순위 분리, 최소 표수/동률/빈 Topic, 종료 결과 불변 |
| 일일 투표 Mission | 첫 유효 투표에서 진행도 지연 생성, 목표 달성·보상 | 미접속 사용자 행 없음, 동시 10번째 투표에도 완료·보상 한 번, 이후 투표 허용 |

D06/D07/D08 결정 전 수치나 알고리즘을 확정하지 않는다. 보상 요청 경계는 마련하되 실제 Token 지급은 다음 단계다.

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
