# 외부 서비스 연동 설계

아래 경로·필드·처리 방식은 담당자 합의를 위한 초안이다.

> **2026-09-18 갱신.** 이 문서를 쓸 당시와 달리 두 서비스의 코드가 이미 저장소에 있다.
> FastAPI는 [`05_ML/`](../../05_ML/README.md), listener는 [`03_Chain/listener/`](../../03_Chain/listener/README.md)다.
> 아래 AI Tagging 절의 비동기 job 계약은 **실제 구현과 다르다** — 상세는 각 절의 주석과
> [통합 API 명세서](../../docs/API_명세서.md)를 따른다.

Blockchain 관련 미정 계약과 Vote 설계 선행 조건은 [블록체인 연동 후속 확인 사항](features/blockchain-open-items.md)에서 관리한다.

## 공통 신뢰성

외부 HTTP 호출을 긴 DB 트랜잭션 안에서 기다리지 않는다. 업무 변경과 Job/Outbox 저장을 한 DB 트랜잭션에서 커밋하고 Worker가 전달한다. Job에는 requestId, payload version/hash, attempt, timeout, nextRetryAt, leaseUntil, error를 저장한다. 횟수·backoff는 외부 SLA 합의 후 설정한다.

같은 requestId는 같은 payload만 허용한다. 동일 ID에 다른 payload는 충돌이다. 응답 유실 시 조회로 확인한 뒤 재전송한다. 내부 API는 서비스 인증·TLS·요청 검증을 적용하고 callback은 인증 및 이벤트 중복 검사를 거친다. 재시작 시 lease가 만료된 작업부터 회수한다.

## AI Tagging

> ⚠️ **아래 비동기 job 계약은 구현되지 않았다(2026-09-18 확인).** 실제 ML 서버는
> 동기 endpoint 하나(`POST /analyze`, `multipart/form-data`)로 태그와 유해 판정을 함께
> 돌려준다. 어휘는 `GET /vocabulary`로 받는다. 현재 계약은
> [통합 API 명세서 §4](../../docs/API_명세서.md)가 정본이다.
>
> **Spring은 아직 ML을 호출하지 않는다.** compose가 `ML_BASE_URL`을 넘기지만 읽는 코드가
> 없고, ML README는 설정 키를 `AI_BASE_URL`로 적고 있다. 배선 전에 이름부터 맞춰야 한다.
>
> 아래 표는 동기/비동기를 다시 논의할 때의 출발점으로만 남긴다.

| 항목 | 계약 초안 (미구현) |
| --- | --- |
| 요청 | POST /internal/v1/tagging-jobs |
| 필드 | jobId, artworkId, revision, imageReadUrl, taxonomyVersion |
| 접수 | 202, 외부 jobId와 status |
| 조회 | GET /internal/v1/tagging-jobs/{jobId} |
| 결과 | jobId, revision, modelVersion, tags[{category, code, confidence}], status, errorCode |

Spring은 허용한 이미지 접근 URL만 생성하고 원문 Prompt는 보내지 않는다. URL 만료 재시도 시 같은 객체를 위한 새 URL을 발급할 수 있으나 업무 payload의 객체 식별자·revision은 유지한다. AI는 추론을 담당하고 Spring은 tag category/code, confidence 범위, 중복, 최대 개수와 최신 revision을 검증한 뒤 Tag 연결과 Job 성공을 원자적으로 저장한다. 네트워크 오류가 작품 등록 성공을 취소하지 않는다.

AI Mentoring은 별도 동의/권한 계약이 필요하며 Tagging 계약을 그대로 재사용하지 않는다. 타인의 비공개 원문을 검색 컨텍스트나 결과로 전달하지 않고 승인된 패턴 데이터만 활용한다.

## Vote Batch / Ranking Snapshot

| Spring Boot | Blockchain Service |
| --- | --- |
| 유효 Vote 원본 저장·Batch 회원/순서 고정 | 합의된 Leaf에서 Merkle Tree/Root 생성 |
| cutoff 및 집계 완료 확인·Snapshot payload 고정 | Snapshot hash 계산/검증·컨트랙트 기록 |
| 업무 requestId, 상태 DB 관리, 공개 RPC receipt·컨펌 확인 | tx 전송, Merkle Tree/Root·proof 계산 |
| Portfolio·본인 Vote 검증 자료 조합 | proof 및 온체인 검증 정보 제공 |

현재 listener의 실제 쓰기 계약은 `/ops/season/seal`과 `/ops/checkpoint/seal`이며 202와 txHash를 반환한다. Spring은 공개 RPC로 receipt를 직접 확인하고 txHash만으로 CONFIRMED 처리하지 않는다. 경기 로그 입력과 Node에서 계산한 leaf·root·proof를 Spring에 전달하는 내부 API는 아직 확정되지 않았으므로 시즌 봉인 구현 전에 별도 합의한다.

Vote Batch 입력에는 seasonId, batchId, schemaVersion, leafVersion과 SELECTED Vote만 포함한다. 각 표에는 voteId, 양쪽 artworkId, selectedArtworkId, votedAt이 필요하다. 개인정보/로그인 ID와 Redis pair token은 제외한다. Node는 작은 작품 ID를 workA로 정규화한 뒤 selectedArtworkId로 choice를 유도한다. votedAt은 UTC epoch 초로 버림 처리한다. 한 Vote는 `votes.vote_batch_id`, `leaf_index`, `leaf_hash`로 최대 한 Batch에 속하고 SKIPPED는 DB 기록만 유지한 채 Rating·보상·봉인에서 제외한다.

Snapshot은 snapshotId, seasonId, version, cutoff, algorithmVersion, parameters, rankingPolicyVersion, eligibleCount, orderedEntries를 전달한다. Entry는 artworkId, rating, wins, losses, comparisonCount, rank, percentile을 담고 산정 불가 값은 명시한다. cutoff는 시간만이 아니라 고정된 수락 표 집합/집계 체크포인트를 식별해야 한다.

### 구현 전 반드시 공동 확정할 직렬화

- UTF-8, 필드 순서·null·시간 정밀도·정수/소수 문자열·배열 정렬 방식
- Hash 알고리즘·domain separation·Leaf 필드 및 순서
- 홀수 Leaf 처리·노드 연결 순서·proof 방향·빈 Batch 처리
- Snapshot 정규 바이트와 hash 산출 주체, 스키마 버전

일반 JSONB를 다시 출력한 바이트를 해시하지 않는다. 합의된 canonical bytes를 불변 파일/텍스트로 보존하고 DB JSONB는 조회용으로 사용한다. Merkle leaf·root·proof와 Snapshot hash 계산은 Node 구현을 정본으로 하고 Frontend 검증 구현과 골든 벡터로 교차 확인한다. Spring은 Java 계산 구현을 추가하지 않고 입력 원본 및 Node가 돌려준 결과를 저장한다.

### 마감 및 복구

1. Topic을 FINALIZING으로 전환하고 수락 중인 투표의 DB 커밋 완료를 기다린다.
2. 미배치 유효 표를 마지막 Batch에 배정한다. `(vote_id)` 유일 제약으로 중복 포함을 막는다.
3. Rating 계산 완료를 확인하고 Snapshot/Entries와 봉인 요청을 저장한다.
4. Topic을 CLOSED로 전환한다. 봉인은 별도 재시도 가능하며 Portfolio에 pending/failed를 표시한다.
5. 성공 receipt의 chain/contract/referenceId/payload hash와 컨펌을 검증한다. reorg 시 검증 완료 표시를 해제하고 재조정한다.

Chain 업무 의도 하나는 `blockchain_requests` 한 행이다. `reference_type`과 `reference_id`로 지갑 보상, 작품 등록, 세션·시즌·Batch·Snapshot을 공통 식별하며, 재전송에 필요한 `canonical_payload`와 그 hash를 불변으로 보존한다. 실제 전송은 같은 Request 아래 `blockchain_transaction_attempts`를 매 시도마다 추가한다. 타임아웃·nonce 충돌·가스 조정으로 새 tx가 생겨도 Request와 payload hash는 유지한다. 성공하면 Request를 `CONFIRMED`로 바꾸고 `final_attempt_id`로 최종 Attempt를 가리킨다. Request에는 최종 결론을, Attempt에는 tx hash·nonce·블록·오류를 포함한 전체 전송 이력을 둔다.

운영자는 실패 Job 재개, 영구 실패 보류, 원본 hash 불일치 점검을 수행한다. 실패를 감추고 새 payload로 같은 requestId를 재사용하지 않는다.

### 검증의 범위

검증 페이지는 저장된 Snapshot canonical bytes의 hash와 체인 값을 비교한다. Vote proof는 해당 Leaf의 Batch 포함 여부를 확인한다. 컨트랙트 주소·chainId·txHash·block 정보·schemaVersion을 함께 제공한다. 봉인 이후 변경 탐지는 가능하지만 **봉인 전 조작, 누락 표, 평가 공정성 자체를 자동 증명하지 않는다**.

## Token Provider

단순 `void earn/spend`는 비동기 체인 상태와 중복 지급을 표현하기 어려워 아래 업무 계약을 제안한다.

```text
getBalance(userId) → amountRaw, unit, provider, asOf
requestTransfer(operationId, fromAccount, toAccount, amountRaw, reason, reference)
    → operationId, REQUESTED/PENDING/CONFIRMED/FAILED
getOperation(operationId) → status, externalOperationId, txHash, errorCode
```

활동 보상은 시스템 계정→사용자, 구매는 사용자→Creator, 환불은 원거래를 참조한 역방향 거래다. 발행/소각은 별도 Provider 정책으로 정의한다. Java long으로 ERC-20 최소 단위 범위를 가정하지 말고 BigInteger와 DB numeric(78,0)을 제안한다. 단위·최대치·양수 검증은 D09 확정 후 SQL/DTO에 반영한다.

DB Provider는 원장·잔액·접근권을 원자적으로 처리한다. Blockchain Provider는 외부 operationId로 조정하고 확인된 성공을 DB에 멱등 반영한다. 차감과 Creator 지급이 서로 다른 체인 거래라면 중간 실패 보상/예약이 필요하므로 가능하면 원자적 이전 계약을 합의한다.

체인→DB 전환은 코드 교체만으로 끝나지 않는다. 거래 동결 → 진행 중 요청 정리 → 확정 블록 기준 잔액 Snapshot → 사용자 매핑·총액 검산 → DB 이관 → Provider 전환 → 대사 순서를 별도 운영 계획으로 승인해야 한다. 이 문서 작업에서는 어떤 Provider나 잔액도 변경하지 않았다.
