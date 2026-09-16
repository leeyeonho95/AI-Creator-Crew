# 블록체인 연동 후속 확인 사항

- 상태: 진행 중
- 최종 수정일: 2026-09-16
- 목적: 현재 브랜치 범위 밖이지만 Vote·Reward·Season 구현 전에 반드시 다시 확인할 계약과 설계 조건을 보존한다.

## 사용 방법

Vote, Reward, Season 또는 블록체인 재시도 기능의 설계를 시작할 때 이 문서를 먼저 확인한다. 항목을 해결하면 관련 Jira Story와 구현 문서를 연결하고 상태를 `RESOLVED`로 변경한다. 미정 항목을 추측으로 구현하지 않는다.

## 전달받은 Vote 설계 조건

| 항목 | 적용 원칙 | 적용 시점 |
| --- | --- | --- |
| 승자 저장 | DB에는 `selected_artwork_id`를 저장하고 Chain 전달 시에만 정규화된 workA를 기준으로 `choice`를 유도한다. | Vote |
| SKIPPED | DB 감사 기록은 보존하되 Rating, 보상 `pairCount`, Merkle 및 CSV에서 제외한다. | Vote, Rating, Reward, Season |
| 투표 시각 | DB의 `timestamptz` 원본을 보존하고 Chain·CSV 전달 시 UTC epoch 초로 버림 처리한다. | Vote, Season |
| 시즌 소속 | 시간 범위로 추론하지 않고 `votes.season_id`로 명시한다. | Vote, Season |
| Merkle 계산 | Node의 Chain 구현을 계산 정본으로 사용하고 Backend Java에서 다시 구현하지 않는다. | Season |
| Claim과 Vote 연결 | 전역 `processing_sequence`의 `first_sequence`~`last_sequence` 범위를 사용하지 않는다. 동시 사용자 Vote가 섞일 수 있으므로 `votes.reward_claim_id` 또는 연결 테이블을 사용한다. | Vote, Reward |
| 응답 시간 | `response_time_ms`는 클라이언트 값을 신뢰하지 않고 Pair 발급 시각과 서버 수신 시각으로 Backend가 계산한다. | Vote, Reward |
| 지급 상태 책임 | `reward_claims`는 자격과 지급 업무를 기록하고 `blockchain_requests`를 참조한다. txHash와 Chain 트랜잭션 상태를 양쪽 테이블에 중복 저장하지 않는다. | Reward |
| Reward ID | 투표 세션과 게임 세트가 온체인 `rewardedSessions` key 공간을 공유하므로 하나의 영구 Sequence를 사용한다. 테스트에서 소진한 900,000,001 이상과 운영 범위를 분리한다. | Reward |

## BC-OPEN-001 Merkle 계산 연동 계약

| 항목 | 내용 |
| --- | --- |
| 상태 | `OPEN` |
| 재확인 시점 | `feat/BE/season-sealing` 설계 시작 전 |
| 담당 | Backend + Chain |
| 현재 가능한 것 | `03_Chain/listener/src/merkle.js`에 계산 및 proof 생성 로직이 존재한다. |
| 현재 부족한 것 | 실제 경기 입력을 받는 방법과 계산 결과를 Backend에 전달하는 API가 없다. `/ops/season/seal`은 이미 계산된 Root를 입력받는다. |

확정해야 할 내용:

- 시즌 봉인을 시작하는 주체
- Listener가 Backend 경기 로그 API를 호출하는지 여부
- 계산한 leaf hash, root와 proof의 전달 API
- 시즌 데이터 동결 및 cutoff 시점
- 동일 시즌 요청의 멱등성 key
- 계산 실패와 부분 저장의 복구 책임

완료 조건:

- 고정된 시즌 Vote 집합으로 Node가 Merkle 결과를 계산한다.
- Backend가 동일 시즌의 결과를 중복 없이 저장한다.
- 공개 CSV와 Frontend 검증 결과가 봉인된 Root와 일치한다.

## BC-OPEN-002 Listener requestId 멱등성 및 조회

| 항목 | 내용 |
| --- | --- |
| 상태 | `OPEN` |
| 재확인 시점 | 자동 재시도 또는 `UNKNOWN` 복구 기능 도입 전 |
| 담당 | Backend + Chain |
| 현재 처리 | read timeout은 `UNKNOWN`으로 저장하고 자동 재전송하지 않는다. |
| 현재 제약 | Listener 요청에 Spring의 `requestId`가 전달되지 않아 응답 유실 후 txHash를 복구할 수 없다. |

권장 Listener 계약:

```text
POST /ops/...
{ requestId, ...payload }

GET /ops/requests/{requestId}
→ requestId, payloadHash, txHash, status
```

- 같은 `requestId`와 같은 payload는 기존 결과를 반환한다.
- 같은 `requestId`와 다른 payload는 충돌로 거부한다.
- Backend가 재시작되거나 202 응답을 잃어도 requestId로 txHash를 복구할 수 있어야 한다.

완료 조건:

- timeout 이후 중복 트랜잭션 없이 상태를 복구할 수 있다.
- 그전까지 Backend는 `UNKNOWN` Attempt를 자동 재전송하지 않는다.

## 관련 문서

- [Blockchain Client 및 가입 보상 연동 설계](blockchain-client-design.md)
- [Backend 외부 서비스 연동 설계](../integration-design.md)
- [Backend DB migration 계획](../database/migration-plan.md)
- [Chain Backend 연동 요청](../../../03_Chain/docs/백엔드_연동_요청.md)
- [Chain Backend 검증 요청](../../../03_Chain/docs/백엔드_검증_요청.md)
