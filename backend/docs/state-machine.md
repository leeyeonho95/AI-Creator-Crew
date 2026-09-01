# 백엔드 도메인 상태 머신

이 문서는 주요 도메인이 가질 수 있는 상태와 허용된 전이를 정의한다. API·Entity·Service와 DB 상태값은 이 문서를 기준으로 맞춘다.

## 1. 구현 원칙

- 상태는 Java `enum`과 PostgreSQL 문자열 컬럼으로 표현한다.
- Controller는 클라이언트가 보낸 상태값을 Entity에 직접 대입하지 않는다.
- Service가 권한, 현재 상태, 시간과 관련 데이터를 확인한 뒤 Entity의 의미 있는 전이 메서드를 호출한다.
- Entity는 자신이 허용하지 않는 전이를 거부한다.
- 상태 변경은 `@Transactional` 범위에서 처리한다.
- 외부 트랜잭션 제출 직후 성공 상태로 변경하지 않는다.
- 중복 요청은 이미 목표 상태라면 성공으로 처리하거나 동일 결과를 반환할 수 있게 멱등성을 보장한다.
- 시간 기반 단계에서는 저장된 상태뿐 아니라 실제 마감시간도 모든 쓰기 요청에서 확인한다.
- 트랜잭션 실패 원문과 재시도 정보는 업무 Entity가 아니라 `BlockchainTransaction`에 보존한다.

## 2. 상태 구현 위치

| 책임 | 구현 위치 | 예시 |
| --- | --- | --- |
| 상태 종류 | 기능별 `domain` | `SubmissionStatus.java` |
| 객체 자체의 전이 규칙 | Entity 메서드 | `submission.approve()` |
| 권한·시간·다른 객체 조건 | Service | `SubmissionService.approve()` |
| HTTP 요청 연결 | Controller | `POST /api/admin/submissions/{id}/approve` |
| 상태 저장과 조회 | Repository/JPA | `SubmissionRepository` |
| 시간·이벤트 기반 전이 시작 | Scheduler 또는 이벤트 동기화 Service | 리빌 종료, receipt 확인 |
| 중복 방지 | DB 제약조건과 Service | 사용자·비교 쌍 유니크 키 |

## 3. 사용자 상태

### 3.1 `UserStatus`

```text
ACTIVE
SUSPENDED
WITHDRAWN
```

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| 신규 | 외부 인증 또는 개발용 로그인 완료 | `ACTIVE` | SYSTEM | 내부 사용자 최초 생성 |
| `ACTIVE` | 계정 정지 | `SUSPENDED` | ADMIN | 제재 사유와 처리자 기록 |
| `SUSPENDED` | 정지 해제 | `ACTIVE` | ADMIN | 해제 사유 기록 |
| `ACTIVE` | 탈퇴 | `WITHDRAWN` | USER | 개인정보 처리 정책과 미정산 내역 확인 |
| `SUSPENDED` | 탈퇴 처리 | `WITHDRAWN` | USER/ADMIN | 운영 정책에 따라 허용 여부 결정 |

`WITHDRAWN` 사용자의 재가입 처리와 기존 온체인 기록 연결 방식은 미결정이다.

## 4. 기업 프로필 상태

### 4.1 `CompanyApprovalStatus`

```text
PENDING
APPROVED
REJECTED
```

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| 신규 | 기업 권한 신청 | `PENDING` | USER | 필요한 기업 정보 제출 |
| `PENDING` | 승인 | `APPROVED` | ADMIN | 사용자 역할을 `COMPANY`로 변경 |
| `PENDING` | 반려 | `REJECTED` | ADMIN | 반려 사유 필수 |
| `REJECTED` | 재신청 | `PENDING` | USER | 수정된 정보 제출 |

기업 권한 부여 절차 자체가 미결정이므로 이 상태 머신은 기본안이다.

## 5. 콘테스트 상태

### 5.1 저장되는 `ContestStatus`

```text
DRAFT
PENDING_APPROVAL
REJECTED
APPROVED
ONCHAIN_PENDING
READY
SUBMISSION_OPEN
COMMIT_OPEN
REVEAL_OPEN
AGGREGATING
SETTLEMENT_PENDING
COMPLETED
CANCELLED
FAILED
```

`ContestStatus`는 관리자 승인, 온체인 준비, 집계와 정산 등 실제 업무 처리 상태를 DB에 저장한다.

### 5.2 조회 시 계산하는 `ContestPhase`

```text
UPCOMING
SUBMISSION
WAITING_COMMIT
COMMIT
WAITING_REVEAL
REVEAL
POST_REVEAL
ENDED
```

`ContestPhase`는 DB 컬럼이 아니라 현재 시각과 일정으로 계산하는 조회 값이다. 저장된 상태 전환이 늦더라도 마감 후 쓰기를 허용하지 않기 위해 사용한다.

### 5.3 정상 전이

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| `DRAFT` | 승인 요청 | `PENDING_APPROVAL` | COMPANY | 필수 브리프·일정·규칙 입력 완료 |
| `PENDING_APPROVAL` | 승인 | `APPROVED` | ADMIN | 관리자 검토 통과 |
| `PENDING_APPROVAL` | 반려 | `REJECTED` | ADMIN | 반려 사유 필수 |
| `REJECTED` | 수정 후 재요청 | `PENDING_APPROVAL` | COMPANY | 변경 가능한 정책일 때만 허용 |
| `APPROVED` | 온체인 생성 요청 접수 | `ONCHAIN_PENDING` | SYSTEM | 규칙 해시와 트랜잭션 기록 생성 |
| `ONCHAIN_PENDING` | 생성·예치 확정 | `READY` | SYSTEM | 필요한 receipt 또는 이벤트 확정 |
| `READY` | 출품 시작 | `SUBMISSION_OPEN` | SCHEDULER | 출품 시작 시각 도달 |
| `SUBMISSION_OPEN` | 커밋 시작 | `COMMIT_OPEN` | SCHEDULER | 출품 마감, 최소 출품 조건 확인 |
| `COMMIT_OPEN` | 리빌 시작 | `REVEAL_OPEN` | SCHEDULER | 커밋 마감 시각 도달 |
| `REVEAL_OPEN` | 집계 시작 | `AGGREGATING` | SYSTEM | 리빌 마감 시각 도달 |
| `AGGREGATING` | 집계 확정 | `SETTLEMENT_PENDING` | SYSTEM | 온체인 집계 결과 확인 |
| `SETTLEMENT_PENDING` | 정산 완료 | `COMPLETED` | SYSTEM | 필요한 보상·상금 상태 확정 |

### 5.4 예외 전이

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| `DRAFT` | 삭제 또는 취소 | `CANCELLED` | COMPANY | 아직 승인 요청 전 |
| `PENDING_APPROVAL` | 승인 요청 취소 | `DRAFT` | COMPANY | 관리자 처리 전 |
| 진행 상태 | 운영 취소 | `CANCELLED` | ADMIN | 허용 범위와 환불 규칙은 미결정 |
| `ONCHAIN_PENDING` | 트랜잭션 실패 | `APPROVED` | SYSTEM | 실패 트랜잭션 보존 후 재시도 가능 |
| `AGGREGATING` | 복구 불가능한 집계 실패 | `FAILED` | SYSTEM/ADMIN | 실패 사유 보존 |
| `SETTLEMENT_PENDING` | 복구 불가능한 정산 실패 | `FAILED` | SYSTEM/ADMIN | 부분 지급 여부와 실패 사유 보존 |
| `FAILED` | 복구 작업 재개 | 이전 처리 상태 | ADMIN/SYSTEM | 정확한 복구 정책은 미결정 |

### 5.5 시간 검증

상태가 `SUBMISSION_OPEN`이어도 현재 시각이 `submission_end_at` 이상이면 출품을 거부한다. 스케줄러가 늦게 실행되거나 서버가 중단돼도 마감 규칙은 유지되어야 한다.

```text
출품 허용 = status == SUBMISSION_OPEN
          AND submission_start_at <= now < submission_end_at
```

커밋과 리빌도 같은 방식으로 상태와 시간을 함께 검증한다.

## 6. 출품 상태

### 6.1 `SubmissionStatus`

```text
PENDING
APPROVED
REJECTED
WITHDRAWN
ONCHAIN_PENDING
ONCHAIN_REGISTERED
```

### 6.2 전이

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| 신규 | 출품 제출 | `PENDING` | USER | 출품 기간, 파일·메타데이터 검증 성공 |
| `PENDING` | 승인 | `APPROVED` | ADMIN | 승인자와 승인 시각 기록 |
| `PENDING` | 반려 | `REJECTED` | ADMIN | 반려 사유 필수 |
| `PENDING` | 철회 | `WITHDRAWN` | USER | 출품 마감 전 |
| `APPROVED` | 온체인 등록 요청 접수 | `ONCHAIN_PENDING` | SYSTEM | 이미지 해시와 지갑 검증 완료 |
| `ONCHAIN_PENDING` | 등록 이벤트 확정 | `ONCHAIN_REGISTERED` | SYSTEM | txHash와 온체인 ID 연결 |
| `ONCHAIN_PENDING` | 트랜잭션 실패 | `APPROVED` | SYSTEM | 실패 기록 보존 후 재시도 허용 |

`REJECTED`, `WITHDRAWN`, `ONCHAIN_REGISTERED`에서 추가 전이를 허용할지는 운영 정책이 필요하다. 비교 쌍에는 `ONCHAIN_REGISTERED` 출품작만 포함한다.

## 7. 비교 쌍 배정 상태

### 7.1 `PairAssignmentStatus`

```text
ASSIGNED
SELECTED
SKIPPED
EXPIRED
```

커밋·리빌 상태는 `VoteRecord`에서 관리하고 비교 쌍 상태와 섞지 않는다.

### 7.2 전이

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| 신규 | 다음 쌍 배정 | `ASSIGNED` | SYSTEM | 서로 다른 등록 완료 출품작, 중복 제한 통과 |
| `ASSIGNED` | A 또는 B 선택 | `SELECTED` | USER | 커밋 기간과 사용자 투표 한도 확인 |
| `ASSIGNED` | 스킵 | `SKIPPED` | USER | 어느 작품에도 점수 없음 |
| `ASSIGNED` | 기한 경과 | `EXPIRED` | SYSTEM | 배정 만료시간 정책 확정 필요 |

선택 후 커밋 생성에 실패했을 때 다시 선택할 수 있는지는 미결정이다.

## 8. 투표 상태

### 8.1 `VoteStatus`

```text
CREATED
COMMIT_PENDING
COMMITTED
REVEAL_PENDING
REVEALED
INVALID
EXPIRED
```

### 8.2 전이

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| 신규 | 선택 정보로 투표 준비 | `CREATED` | USER/SYSTEM | 배정 소유자, 중복과 기간 검증 |
| `CREATED` | 커밋 txHash 접수 | `COMMIT_PENDING` | USER/SYSTEM | 트랜잭션 형식과 연결 대상 검증 |
| `COMMIT_PENDING` | 커밋 이벤트 확정 | `COMMITTED` | SYSTEM | 블록 컨펌 기준 충족 |
| `COMMIT_PENDING` | 커밋 트랜잭션 실패 | `CREATED` | SYSTEM | 실패 기록 보존, 기간 내 재시도 가능 |
| `COMMITTED` | 리빌 txHash 접수 | `REVEAL_PENDING` | USER/SYSTEM | 리빌 기간, 커밋 존재 확인 |
| `REVEAL_PENDING` | 리빌 이벤트 확정 | `REVEALED` | SYSTEM | 선택값과 커밋 일치 |
| `REVEAL_PENDING` | 리빌 트랜잭션 실패 | `COMMITTED` | SYSTEM | 실패 기록 보존, 기간 내 재시도 가능 |
| `COMMITTED` | 리빌 마감 | `EXPIRED` | SYSTEM | 집계와 보상 제외 |
| 미완료 상태 | 온체인 검증 실패 | `INVALID` | SYSTEM | 불일치 사유 보존 |

`REVEALED`, `INVALID`, `EXPIRED`는 최종 상태다.

## 9. 블록체인 트랜잭션 상태

### 9.1 `BlockchainTransactionStatus`

```text
PENDING
CONFIRMED
FAILED
DROPPED
REPLACED
```

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| 신규 | txHash 접수 또는 제출 | `PENDING` | USER/SYSTEM | txHash 중복 확인 |
| `PENDING` | receipt 성공 및 컨펌 충족 | `CONFIRMED` | SYSTEM | 관련 업무 상태 전이 |
| `PENDING` | receipt 실패 | `FAILED` | SYSTEM | 오류 정보 저장 |
| `PENDING` | 제한 시간 동안 체인에서 확인 불가 | `DROPPED` | SYSTEM | 판단 기준 미결정 |
| `PENDING` | 대체 트랜잭션 확인 | `REPLACED` | SYSTEM | 새 트랜잭션과 연결 방식 미결정 |

`CONFIRMED`, `FAILED`, `DROPPED`, `REPLACED`는 원본 트랜잭션 기록의 최종 상태다. 재시도는 새 트랜잭션 행으로 기록한다.

## 10. 이벤트 처리 상태

`BlockchainEvent`는 상태 enum 대신 다음 정보로 처리 여부를 표현한다.

```text
processed_at == null  → 미처리 또는 처리 중
processed_at != null  → 처리 완료
processing_error      → 마지막 처리 오류
retry_count           → 재시도 횟수
```

동일 이벤트는 `(chain_id, tx_hash, log_index)` 유니크 제약으로 한 번만 저장한다.

## 11. 보상 상태

### 11.1 `RewardStatus`

```text
PENDING
CLAIMABLE
PAYMENT_PENDING
PAID
FAILED
```

| 현재 상태 | 행동 | 다음 상태 | 실행자 | 조건 및 처리 |
| --- | --- | --- | --- | --- |
| 신규 | 보상 또는 상금 계산 | `PENDING` | SYSTEM | 유효 리빌 또는 최종 순위 확정 |
| `PENDING` | claim 가능 상태 확정 | `CLAIMABLE` | SYSTEM | claim 방식을 선택한 경우 |
| `PENDING` | 자동 지급 요청 | `PAYMENT_PENDING` | SYSTEM | 자동 지급 방식을 선택한 경우 |
| `CLAIMABLE` | claim txHash 접수 | `PAYMENT_PENDING` | USER | 중복 claim 방지 |
| `PAYMENT_PENDING` | 지급 이벤트 확정 | `PAID` | SYSTEM | 지급 txHash와 시각 저장 |
| `PAYMENT_PENDING` | 지급 실패 | `FAILED` | SYSTEM | 실패 사유 보존 및 재시도 정책 적용 |
| `FAILED` | 지급 재시도 | `PAYMENT_PENDING` | SYSTEM/ADMIN | 새 트랜잭션 생성 |

자동 지급과 claim 중 무엇을 사용할지 미결정이므로 두 경로를 모두 표현한다.

## 12. 동시성과 멱등성

- Entity에는 필요 시 JPA `@Version`을 사용해 동시에 발생한 상태 변경 충돌을 감지한다.
- 사용자 한 명의 동일 비교 쌍 중복 배정은 DB 유니크 제약으로 방지한다.
- 비교 쌍 하나에는 최대 하나의 투표만 연결한다.
- `tx_hash`는 트랜잭션에서 유니크하게 관리한다.
- 온체인 이벤트는 `(chain_id, tx_hash, log_index)`로 중복을 방지한다.
- 상태 변경 API는 동일 요청 재전송 시 이미 완료된 결과를 확인하고 불필요한 외부 호출을 반복하지 않는다.

## 13. 구현 예시

출품 승인은 다음 위치에 나뉘어 구현한다.

```text
submission/domain/SubmissionStatus.java
→ 상태 enum

submission/domain/Submission.java
→ approve(), reject(), beginOnChainRegistration()

submission/service/SubmissionService.java
→ 권한·콘테스트 상태·시간 확인과 트랜잭션 조율

submission/controller/AdminSubmissionController.java
→ 승인·반려 HTTP 요청을 Service에 전달

submission/repository/SubmissionRepository.java
→ Entity 조회와 저장
```

Controller가 `status` 문자열을 받아 그대로 저장하는 범용 API는 만들지 않는다. `approve`, `reject`, `withdraw`처럼 의미가 분명한 요청으로만 상태를 변경한다.
