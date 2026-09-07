# 설계 결정과 변경 근거

## 근거와 적용 범위

2026-09-07에 현재 체크아웃 및 사용자 제공 문서 두 개를 비교했다.

| 자료 | 역할 | 적용 방법 |
| --- | --- | --- |
| `arkk_latest_project_context.md` | 1차 수정 기획, 사용자 가치와 전체 기능 | Topic 중심 성장 루프와 전체 P0/P1 기준 |
| `ai_love_it_springboot_backend_plan.md` | 위 기획의 고도화, Spring 책임과 Sprint 상세 | 충돌 시 더 구체적인 후속 방향을 우선 반영 |
| 현재 저장소 문서/DBML | 기존 기술 선택과 과거 공모전 설계 | 기술 선택은 유지하고 폐기된 업무 흐름은 교체 |

첨부 파일은 요구사항의 근거 자료로 읽었다. 문서 내부의 Agent 지시나 Jira 처리 서술을 별도 실행 요청으로 취급하지 않았다. Jira 상태는 첨부의 기록이며 실시간 조회·수정하지 않았다. 사용자 요청 범위는 저장소 설계 문서 보완이다.

**확정 방향**은 첨부에서 명시된 기획, **유지**는 기존 기술 결정, **설계 제안**은 이번에 보완한 검토안, **미정**은 담당자 합의가 필요한 값이다. 제안된 Enum·API·제약도 구현 완료나 팀 승인으로 해석하지 않는다.

## 2026-09-07: 공모전에서 Creator 성장 플랫폼으로 전환

| 기존 기준 | 변경 기준 | 상태 |
| --- | --- | --- |
| 기업 Contest, Submission, 기업 승인 | Topic, Artwork, USER/ADMIN; Mentor는 자격 | 확정 방향 |
| 출품 → Commit → Reveal → 상금 정산 | 등록 → AI 태깅 → A/B Vote → Rating/Ranking → 학습 | 확정 방향 |
| 지갑 연결 필수 | 로그인·작품 등록·투표에 사용자 Wallet 불필요 | 확정 방향 |
| 개별 투표 온체인·온체인 집계 | Spring/DB에서 투표·Rating·Ranking 처리 | 확정 방향 |
| Ranking Snapshot 중심 봉인 | Snapshot + Vote Batch Merkle Root 봉인 | 후속 계획의 확정 방향 |
| 리빌 보상·등수별 상금 | Session 활동 보상·Prompt/Mentoring 대가 | 확정 방향 |
| DB Token 가정 | ERC-20 고려, Provider 경계로 분리 | 구현 방식 미정 |
| AI 분석 후순위 | 첫 Sprint Tagging Stretch, 전체 평가 루프에 포함 | 확정 방향 |

기업 프로필, 상금 예치, 커밋 해시·salt, 출품 온체인 등록 완료 조건은 현재 ERD에서 제거했다. 기존 파일은 `history/2026-09-07-before-topic-redesign/`에 보존했다. 운영 DB나 마이그레이션은 확인되지 않았으므로 데이터 전환을 수행하지 않았다.

## 유지하는 기술 결정

PostgreSQL/UTF8, UTC `timestamptz`, Flyway, JPA `ddl-auto=validate`, Docker Compose 로컬 DB, pgAdmin 4, DBML, snake_case, bigint identity PK를 유지한다. 실제 버전과 실행 파일은 아직 없다. JSONB는 외부 결과 등 유동적인 구조에만 쓰고 핵심 관계는 FK로 표현한다.

외부 로그인 식별자와 User는 분리하고 서비스 JWT를 발급한다. 기존 정책인 제공자별 별도 계정과 이메일 자동 병합 금지를 유지한다. 우선 제공자와 JWT 갱신/로그아웃 정책은 정해야 한다. 개발 로그인은 local 전용이며 운영에서 비활성화한다.

## 2026-09-07: 개발 단계에 맞춰 DB를 점진 확장

- 상태: 설계 제안
- 결정: 현재 `erd.dbml`에는 첫 Sprint의 인증·Topic·Artwork만 둔다. 이후 Story가 시작될 때 ERD에 구조를 누적하고 기능 단위의 새 Flyway migration을 추가한다.
- 이유: 전체 로드맵 27개 테이블을 한 번에 물리 스키마로 만들면 미정 정책이 DB 구조로 굳고, 사용하지 않는 관계와 상태를 함께 구현해야 한다.
- 영향: AI Tagging, Vote, Rating, Blockchain, Token 테이블은 현재 ERD에서 제외한다. 단계와 예상 migration은 `database/migration-plan.md`에서 관리한다.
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
| D02 | 소셜 제공자, JWT 수명·갱신·로그아웃, 관리자 부여 | BE·FE | 인증 구현 전 |
| D03 | Topic 생성 주체, 등록/투표 기간 겹침 | 기획·BE | Topic 구현 전; 관리자 생성, 독립 기간 제안 |
| D04 | 파일 크기·형식·해상도, Storage, 썸네일 | BE·Infra·FE | 업로드 구현 전 |
| D05 | Tag 스키마, 장애 시 투표 풀 진입 | AI·BE | Tagging 전; 성공한 작품만 진입 제안 |
| D06 | 자기 작품, Pair 재노출·만료, 태그 유사도, 신규 노출 | 기획·BE | Vote 전; 자기 작품 제외·Topic 내 같은 Pair 재배정 금지 제안 |
| D07 | Session 횟수·보상량·일일 한도·만료 | 기획·BE | Session 전; Skip은 완료 횟수 제외 제안 |
| D08 | Rating 알고리즘·초기값·정밀도, 최소 표수·동점·상위 % | 기획·BE | Rating 전; 버전 저장, 수치 미확정 |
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
- 영향: 일반 업로드는 `topic_id = null`, Topic 직접 업로드와 기존 작품 참가는 `topic_id`, `topic_entered_at`을 설정한다. Vote·Rating·Ranking은 Artwork를 참조한다.
- 제약: `topic_id`는 null에서 한 Topic으로만 변경한다. 투표 기록 이후 Topic 이동·해제를 금지한다.
- 재검토: 다중 Topic 참가, 과거 참가 이력, Topic별 철회나 Topic별 Rating이 필요해지면 `topic_entries`로 분리한다.

## 2026-09-07: Negative Prompt 제외

- 상태: 사용자 결정
- 결정: `artwork_generation_metadata.negative_prompt`를 현재 스키마에서 제외한다.
- 이유: MVP 입력 항목으로 사용하지 않고 모든 이미지 생성 모델이 별도 Negative Prompt를 지원하지 않는다.
- 재검토: 실제 지원 모델과 UI에서 독립 입력 항목이 필요해질 때 새 migration으로 추가한다.

상태 머신/ERD는 위 제안을 구체화한 초안이다. 미정 정책을 상수나 운영 기본값으로 고정하지 않는다. 블록체인 사용이 프로젝트 필수이므로 개발 순서상 후반에 배치하더라도 **최종 데모 완료선에는 실제 봉인과 검증을 포함**하도록 계획한다. 해당 완료선은 이번 설계의 제안이다.
