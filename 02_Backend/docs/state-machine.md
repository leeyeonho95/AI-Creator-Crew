# 도메인 상태 머신

아래 상태명은 [정책](domain-policy.md)을 표현한 **설계 제안**이다. 아직 Java enum이나 SQL은 없다. 권한·기간·다른 Entity 조건은 Service, 객체 전이는 Entity, 중복 방지는 DB 제약으로 나눈다. 모든 상태 변경에는 UTC 시각과 필요한 실패 사유를 기록한다.

## User

`ACTIVE → SUSPENDED → ACTIVE`, `ACTIVE/SUSPENDED → WITHDRAWN`. 정지·해제는 관리자, 탈퇴는 본인/운영 정책에 따른다. WITHDRAWN 재활성화와 개인정보 보존은 D13 결정 후 구현한다.

## Topic

```text
DRAFT → PUBLISHED → FINALIZING → CLOSED
  └──────────────→ CANCELLED
```

| 전이 | 주체 / 가드 | 처리 |
| --- | --- | --- |
| DRAFT → PUBLISHED | ADMIN, 필수 규칙·기간 검증 | 평가 정책 버전 고정 |
| PUBLISHED → FINALIZING | Scheduler, vote_end_at 도달 | 새 Vote 차단, cutoff/표 집합 고정 |
| FINALIZING → CLOSED | SYSTEM, 수락 표 집계·Snapshot 저장 완료 | 최종 결과 조회 가능; 봉인 성공과 무관 |
| DRAFT → CANCELLED | ADMIN | 취소 사유 기록 |

공개 이후 취소는 보상·평가 처리 정책이 필요하므로 일반 전이로 허용하지 않는다. 집계 실패 시 FINALIZING에 머물고 Job 실패를 기록하여 재개한다. CLOSED 결과의 정정은 새 Snapshot version으로 수행한다.

`canSubmit = PUBLISHED && submission_start_at <= now < submission_end_at`

`canVote = PUBLISHED && vote_start_at <= now < vote_end_at`

Scheduler 지연에도 쓰기 요청은 위 식을 검사한다. 투표는 Topic 잠금을 공유하고 마감 작업은 배타적으로 획득하는 등, 진행 중 트랜잭션 완료 이후 cutoff를 고정하도록 구현한다.

## Artwork Upload/AI

| 대상 | 상태 전이 | 조건 |
| --- | --- | --- |
| Artwork | 신규 → UPLOAD_PENDING | Topic 등록 기간·파일 선언 검증, 전용 객체 키와 만료 시각 생성 |
| Artwork | UPLOAD_PENDING → ANALYSIS_PENDING | 소유자의 완료 요청, S3 객체·키·크기·MIME 확인 성공과 최초 AI Job 생성. `aicc.ai.enabled=true`일 때 |
| Artwork | UPLOAD_PENDING → ACTIVE | 같은 완료 요청이되 `aicc.ai.enabled=false`. AI Job은 만들되 즉시 `SUCCEEDED`로 닫고 공개한다 |
| Artwork | ANALYSIS_PENDING → ACTIVE/REVIEW_NEEDED/REJECTED | AI 분석 결과 적용. 공개 가능/검토 필요/차단 판정 |
| Artwork | REVIEW_NEEDED → ACTIVE/REJECTED | 관리자 검수(SC-30). 승인은 AI 태그를 함께 적용한다. 되돌리기는 없다 |
| Artwork | UPLOAD_PENDING → UPLOAD_EXPIRED | 만료 시각 경과; 전용 S3 객체 정리 대상 |
| Artwork | ACTIVE → HIDDEN 또는 WITHDRAWN | 공개 중인 작품의 숨김 또는 철회 |
| Artwork | HIDDEN → ACTIVE | ADMIN 복구, 철회는 복구하지 않는 안 |
| AiAnalysisJob | QUEUED → RUNNING → SUCCEEDED/FAILED | 성공 시 revision 일치·Tag 저장과 상태 전이 원자적 |
| AiAnalysisJob | FAILED → QUEUED | 재시도 한도·next_retry_at 충족 |
| AiAnalysisJob | RUNNING → QUEUED | lease 만료 후 동일 jobId로 상태 조회/재시도 |

Topic 작품은 Topic 등록 API가 `UPLOAD_PENDING` Artwork를 신규 생성할 때 `topic_id`를 설정한다. 기존 일반 작품의 참가 전이는 없으며 생성 이후 `topic_id`를 변경하거나 해제하지 않는다.

`UPLOAD_PENDING`, `ANALYSIS_PENDING`, `REVIEW_NEEDED`, `REJECTED`, `UPLOAD_EXPIRED`는 공개 목록에서 제외한다. 평가 후보는 Artwork ACTIVE + 해당 `topic_id` + 현재 분석 revision 성공 + Topic 투표 가능 조건을 모두 만족한다. 업로드 완료 API는 AI 응답을 기다리지 않는다.

**`REVIEW_NEEDED`는 스스로 풀리지 않는다.** 배포 기본값인 `TAG_ENGINE=clip`에는 유해 판정기가 없어 ML이 늘 `decision=review`를 돌려주므로, 관리자 검수(`POST /api/admin/works/{workId}/decide`)가 없으면 작품이 여기 쌓이기만 한다. 승인은 상태만 바꾸지 않고 보류 중 계산해 둔 AI 태그를 `ai_analysis_job_tags`에서 `artwork_tags`로 옮긴다 — 옮기지 않으면 대표 화풍 Tag의 `source`가 `USER`로 남아 WorkRegistry 온체인 등록 후보에서 걸러진다.

이미 `ACTIVE`이거나 `REJECTED`인 작품의 재판정은 없다(`409 REVIEW_NOT_PENDING`). 공개된 작품을 조용히 내리거나 되살리는 경로를 두지 않는다.

`aicc.ai.enabled=false`로 공개된 작품은 `ai_analysis_jobs.tagger_model`·`moderator_model`이 `disabled`이고 대표 화풍 Tag의 `source`가 `USER`다. 이 역시 온체인 등록 후보가 아니다.

## Redis Pair/Vote/MissionProgress

미완료 Pair는 영속 상태 머신이 아니다. Redis에서 `ISSUED` 상태로 TTL 동안 존재하고, 제출 성공 시 원자적으로 소비하거나 만료 시 자동 삭제된다. 새로고침에는 같은 Pair를 반환한다. Redis 유실은 아직 제출하지 않은 화면 배정만 잃으며 DB의 Vote에는 영향을 주지 않는다.

Vote는 제출 시 한 번 생성되는 불변 사건이다. `SELECTED`는 Rating/History와 Mission 진행도를 갱신하고, `SKIPPED`는 선택 사실만 기록한다. 같은 Pair token의 재요청은 기존 결과를 반환하거나 충돌로 거부한다. 사후 무효화는 원표 수정 대신 평가 정정 설계를 거쳐 처리한다.

`MissionProgress: IN_PROGRESS → COMPLETED → REWARDED`

사용자의 해당 날짜 첫 유효 투표에서 행을 지연 생성한다. 목표 도달과 완료 시각 기록은 Vote 트랜잭션 안에서 원자적으로 처리한다. 목표 이후에도 자유 투표는 계속되며 progress는 목표값에서 고정한다. REWARDED는 실제 Token 지급이 한 번 확정됐음을 뜻한다.

## Batch/Snapshot 및 Blockchain 요청

VoteBatch는 BUILDING → READY로 전환하면서 회원 목록·순서·payload를 고정한다. READY 내용은 수정하지 않는다. RankingSnapshot은 완전한 payload를 한 트랜잭션에 저장하는 불변 객체이며, 계산 진행/실패는 Topic FINALIZING과 집계 Job에서 표현한다.

```text
BlockchainRequest: REQUESTED → SUBMITTING → SUBMITTED → CONFIRMED
                           └───────────────→ FAILED
```

- Request는 논리적 봉인 의도와 종합 상태를 나타낸다. REQUESTED에는 아직 Attempt가 없을 수 있고, CONFIRMED일 때 `final_attempt_id`가 최종 성공 Attempt를 가리킨다.
- Attempt는 `CREATED → SUBMITTED → PENDING → CONFIRMED | FAILED | REPLACED`로 전이한다. txHash, nonce, block과 오류는 Attempt에 저장한다.
- 타임아웃은 곧바로 실패로 확정하지 않고 동일 Attempt를 조회한다. 명시적 실패나 replacement가 필요하면 같은 Request 아래 새 Attempt를 만든다.
- reorg 시 Request와 Attempt의 검증 표시를 해제하고 재검증한다. 원본 Vote/Ranking과 payload hash는 유지한다.

## TokenTransaction/PromptAccess

`REQUESTED → PENDING → CONFIRMED | FAILED`; DB Provider는 원장과 권한을 같은 트랜잭션에서 바로 CONFIRMED로 만들 수 있다. Blockchain Provider는 정산 확인 후 CONFIRMED가 된다. 환불은 별도 REFUND 거래이며 원거래의 상태·금액을 덮어쓰지 않는다.

PromptAccess는 CONFIRMED 구매에서만 생성하고 `(user_id, artwork_id)`를 유일하게 한다. Token 실패/진행 중에는 생성하지 않는다. 환불 시 열람권 처리와 체인 확정 후 reorg 보상은 D09/D10 정책으로 결정한다.

## Mentoring (후속 설계 범위)

Question OPEN → RESOLVED는 질문 소유자의 유효 답변 채택으로 수행한다. accepted_answer_id가 같은 질문에 속함을 검증하고 동시 채택을 잠금으로 막는다. MentorQualification ACTIVE/REVOKED는 기준 판정 이력과 함께 관리한다. 삭제·재채택·유료 답변 환불은 D10/D12 확정 후 상세화한다.
