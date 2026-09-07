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
| Artwork | UPLOAD_PENDING → ACTIVE | 소유자의 완료 요청, S3 객체·키·크기·MIME 확인 성공 |
| Artwork | UPLOAD_PENDING → UPLOAD_EXPIRED | 만료 시각 경과; 전용 S3 객체 정리 대상 |
| Artwork | ACTIVE → HIDDEN 또는 WITHDRAWN | ACTIVE는 업로드 검증 완료 의미; 태깅 성공 의미가 아님 |
| Artwork | HIDDEN → ACTIVE | ADMIN 복구, 철회는 복구하지 않는 안 |
| AiAnalysisJob | QUEUED → RUNNING → SUCCEEDED/FAILED | 성공 시 revision 일치·Tag 저장과 상태 전이 원자적 |
| AiAnalysisJob | FAILED → QUEUED | 재시도 한도·next_retry_at 충족 |
| AiAnalysisJob | RUNNING → QUEUED | lease 만료 후 동일 jobId로 상태 조회/재시도 |

Topic 참가는 `Artwork.topic_id: NULL → topicId`와 `topic_entered_at` 설정으로 표현한다. 소유자의 ACTIVE 작품이고 Topic 참가 기간일 때만 허용한다. 이미 Topic이 있거나 투표 기록이 생긴 작품은 다른 Topic으로 이동하거나 null로 되돌리지 않는다.

`UPLOAD_PENDING`과 `UPLOAD_EXPIRED`는 공개 목록에서 제외한다. 평가 후보는 Artwork ACTIVE + 해당 `topic_id` + 현재 분석 revision 성공 + Topic 투표 가능 조건을 모두 만족한다. 첫 Sprint 업로드 완료는 AI 응답을 기다리지 않는다.

## VotePair/VoteSession/Vote

`VotePair: ASSIGNED → ANSWERED | SKIPPED | EXPIRED`

배정 사용자만 응답하며 만료·이미 응답·Topic 마감은 거부한다. 유효 A/B는 ANSWERED, Skip은 SKIPPED이다. Vote는 ACCEPTED/SKIPPED 결과로 한 번 저장하며 별도 커밋·리빌 상태가 없다. 사후 무효화는 원표 수정 대신 평가 정정 설계를 거쳐 처리한다.

`VoteSession: ACTIVE → COMPLETED | EXPIRED`

유효 A/B 수가 target_vote_count에 도달하면 COMPLETED. 완료 횟수 증가와 보상 요청을 같은 DB 트랜잭션에서 처리한다. Skip은 count 제외. COMPLETED는 지급 완료가 아니며 TokenTransaction을 따로 조회한다. 만료된 Session에는 새 Pair/답변을 받지 않는다.

## Batch/Snapshot 및 Blockchain 요청

VoteBatch는 BUILDING → READY로 전환하면서 회원 목록·순서·payload를 고정한다. READY 내용은 수정하지 않는다. RankingSnapshot은 완전한 payload를 한 트랜잭션에 저장하는 불변 객체이며, 계산 진행/실패는 Topic FINALIZING과 집계 Job에서 표현한다.

```text
BlockchainRequest: REQUESTED → SUBMITTED → PENDING → CONFIRMED
                         └──────────────→ FAILED
CONFIRMED → PENDING (reorg 검출 시 재검증)
```

- REQUESTED에는 아직 txHash가 없을 수 있다. SUBMITTED는 외부 operationId/txHash를 받은 단계다.
- PENDING은 체인 포함·컨펌 대기, CONFIRMED는 내용/체인/컨트랙트/receipt와 컨펌 검증 완료다.
- 타임아웃은 error/next_retry_at만 기록하고 상태 조회한다. 명시적 실패를 확인했을 때 FAILED로 전이한다.
- 실패 후 재전송은 같은 업무 requestId와 새 시도 행을 사용한다. 대체 tx는 이전 attempt를 연결한다.
- reorg 시 검증 표시를 해제한다. 원본 Vote/Ranking은 유지하고 같은 payload 재봉인 여부를 조정한다.

## TokenTransaction/PromptAccess

`REQUESTED → PENDING → CONFIRMED | FAILED`; DB Provider는 원장과 권한을 같은 트랜잭션에서 바로 CONFIRMED로 만들 수 있다. Blockchain Provider는 정산 확인 후 CONFIRMED가 된다. 환불은 별도 REFUND 거래이며 원거래의 상태·금액을 덮어쓰지 않는다.

PromptAccess는 CONFIRMED 구매에서만 생성하고 `(user_id, artwork_id)`를 유일하게 한다. Token 실패/진행 중에는 생성하지 않는다. 환불 시 열람권 처리와 체인 확정 후 reorg 보상은 D09/D10 정책으로 결정한다.

## Mentoring (후속 설계 범위)

Question OPEN → RESOLVED는 질문 소유자의 유효 답변 채택으로 수행한다. accepted_answer_id가 같은 질문에 속함을 검증하고 동시 채택을 잠금으로 막는다. MentorQualification ACTIVE/REVOKED는 기준 판정 이력과 함께 관리한다. 삭제·재채택·유료 답변 환불은 D10/D12 확정 후 상세화한다.
