# Blockchain DB 분리 시 데이터 이관

이 문서는 기존 `app` DB의 `blockchain_requests`와 `blockchain_transaction_attempts`를 Blockchain Service 전용 DB로 **한 번** 옮기는 절차다. 스크립트 작성 자체는 DB를 변경하지 않는다. 실제 실행은 Infra 담당자와 점검 시간을 합의한 뒤 백업·복구 권한이 있는 사람이 수행한다. 요청, 지갑 주소, 거래 해시가 CSV에 들어가므로 파일을 저장소에 넣지 않는다.

## 선행 조건

1. 기존 DB를 백업하고 복구 가능한지 확인한다. 모든 Blockchain 요청 생성·제출·영수증 polling과 이를 호출하는 `app` API를 멈춘다. 두 CSV를 별도 명령으로 내보내므로 이 기간에는 **새 요청과 attempt가 전혀 기록되면 안 된다**.
2. 새 전용 DB에 `services/blockchain-service`의 Flyway V1~V5를 적용한다. `blockchain_requests`, `blockchain_transaction_attempts`, `work_registration_confirmation_outbox`가 모두 비어 있어야 한다. Blockchain Service의 제출 worker는 아직 켜지 않는다.
3. Source와 Target이 서로 다른 DB/schema인지 확인한다. Target에 `users`, `artworks` 등 `app` 소유 테이블이 함께 있으면 분리된 DB라고 판정하지 않는다.
4. **보상 청구 누락 확인.** 블록체인을 끈 채(보상 미연결) 돌던 기간의 투표·게임 청구는 `blockchain_requests` 에 요청 행이 없다. `app` V31 이 이런 청구도 "보냄"으로 채우므로 이관·재전송 어느 쪽으로도 나가지 않는다. 이관 전에 아래 두 수를 센다. 0 이 아니면 그 보상을 줄지 사람이 정하고, 준다면 해당 행의 `reward_dispatched_at` 을 `NULL` 로 되돌려 원격 재전송 worker 가 같은 `claimId` 로 보내게 한다.

   ```sql
   SELECT count(*) FROM play_sessions p WHERE p.reward_claim_id IS NOT NULL AND NOT EXISTS (
     SELECT 1 FROM blockchain_requests r WHERE r.request_type = 'SESSION_REWARD'
        AND r.reference_type = 'REWARD_CLAIM' AND r.reference_id = p.reward_claim_id::text);
   SELECT count(*) FROM game_sessions g WHERE g.reward_claim_id IS NOT NULL AND NOT EXISTS (
     SELECT 1 FROM blockchain_requests r WHERE r.request_type = 'GAME_REWARD'
        AND r.reference_type = 'REWARD_CLAIM' AND r.reference_id = g.reward_claim_id::text);
   ```
5. **dev 보상 소급이 끝났는지 확인.** 하루 한도로 거절된(`REJECTED`) 가입·세션 보상은 dev 모놀리스의 소급 러너(`BACKFILL_SESSION_ENABLED` 등, 여러 날 켜 둔다)로만 되살아난다. 이 브랜치는 그 러너를 지웠고 Blockchain Service 에는 부르는 곳이 없다. 소급 로그가 "대상이 없다"를 낸 뒤에 이관한다. 그 전에 옮기면 밀린 보상이 `REJECTED` 인 채로 넘어가 되살릴 길이 없다.
6. `psql`과 PostgreSQL 접근 권한이 필요하다. 아래 `service=aicc_app_source`와 `service=aicc_blockchain_target`은 예시 libpq service 이름이다. 비밀번호는 저장소나 명령줄에 넣지 말고 제한된 권한의 `PGSERVICEFILE`·`PGPASSFILE` 등으로 공급한다.

## 내보내기와 가져오기

다음 명령은 Linux 운영 도구 호스트에서 실행하는 예시다. `<repo>`는 이 저장소의 절대 경로로 바꾼다. 두 CSV는 작업 디렉터리에 생성된다.

```sh
umask 077
mkdir -m 700 -p /secure/aicc-blockchain-cutover/source /secure/aicc-blockchain-cutover/target-check
cd /secure/aicc-blockchain-cutover/source
psql 'service=aicc_app_source' -v ON_ERROR_STOP=1 -f '<repo>/02_Backend/scripts/blockchain-export.psql'
psql 'service=aicc_blockchain_target' -v ON_ERROR_STOP=1 -f '<repo>/02_Backend/scripts/blockchain-import.psql'
```

가져오기 스크립트는 Target이 비어 있지 않으면 중단한다. 하나의 트랜잭션 안에서 요청과 시도의 원래 ID·상태·시간·canonical payload·해시를 보존한다. `CONFIRMED` 요청의 final attempt와 attempt의 self-reference 때문에 요청 → 시도 → 참조 복원 순서로 적재하며, 체크 제약을 복원하고 개수·참조를 확인한 뒤에만 커밋한다. 실패 시 해당 트랜잭션은 롤백된다. Identity sequence는 가져온 최대 ID 다음으로 맞춘다. **중단된 이관을 임의의 upsert로 이어서 실행하지 않는다.** 원인을 수정하고 빈 Target에서 다시 시작한다.

`work_registration_confirmation_outbox`는 기존 모놀리스에 없는 테이블이라 역사 데이터를 만들어 넣지 않는다. 기존에 확정된 작품의 `artworks.onchain_*` 값은 기존 Artwork 데이터에 남는다. 새 Blockchain DB에서 이후 확정되는 요청만 outbox로 전달한다.

## 검산 및 전환

Source의 쓰기를 계속 멈춘 채 Target 데이터를 같은 형식으로 다시 내보내 CSV를 바이트 단위로 비교한다.

```sh
cd /secure/aicc-blockchain-cutover/target-check
psql 'service=aicc_blockchain_target' -v ON_ERROR_STOP=1 -f '<repo>/02_Backend/scripts/blockchain-export.psql'
cmp /secure/aicc-blockchain-cutover/source/blockchain_requests.csv blockchain_requests.csv
cmp /secure/aicc-blockchain-cutover/source/blockchain_transaction_attempts.csv blockchain_transaction_attempts.csv
```

두 `cmp`가 모두 0으로 끝나야 한다. 이후 Target의 `flyway_schema_history`에서 V1~V5 성공 여부와 다음 쿼리를 확인한다.

```sql
SELECT request_type, status, count(*) FROM blockchain_requests
GROUP BY request_type, status ORDER BY request_type, status;
SELECT status, count(*) FROM blockchain_transaction_attempts
GROUP BY status ORDER BY status;
SELECT count(*) FROM blockchain_requests r
JOIN blockchain_transaction_attempts a ON a.id = r.final_attempt_id
WHERE a.blockchain_request_id <> r.id;
```

마지막 쿼리는 0이어야 한다. 그다음 Blockchain Service를 전용 DB와 `BLOCKCHAIN_ENABLED=true`로 시작하고, `app`은 `BLOCKCHAIN_ENABLED=false`, `BLOCKCHAIN_REMOTE_ENABLED=true`, `BLOCKCHAIN_SERVICE_BASE_URL`, `AICC_SERVICE_INTERNAL_KEY`로 실행한다. 앱과 새 서비스가 같은 DB에서 동시에 worker를 돌리지 않는다. 먼저 health와 기존 `GET /internal/v1/requests/{requestId}`의 읽기 결과를 비교하고, 쓰기 API는 별도 시연/점검 계획에 따라 열어야 한다.

Target에서 새 요청을 받기 **전**에는 새 서비스를 멈추고 기존 `app` 경로로 돌아갈 수 있다. Target에서 새 요청·거래가 생긴 뒤에는 Source가 오래된 정본이므로 단순히 설정만 되돌리면 요청이 유실된다. 이 시점의 롤백은 서비스 중지, 새 데이터 검산·역이관 계획 및 담당자 승인 없이는 수행하지 않는다. CSV는 검산 후 조직의 보안 절차에 따라 안전하게 폐기한다.

## 로컬 검증 (2026-09-23, MSA 1단계)

실행하지 않고 **로컬 컨테이너에서 합성 데이터로만** 확인했다. 표본은 `scripts/msa-verify/blockchain-cutover-seed.sql`(요청 6건: 가입·세션·게임·작품 등록, CONFIRMED·SUBMITTED·REQUESTED·REJECTED·UNKNOWN, 교체된 시도의 자기 참조 포함)이다.

| 확인 | 결과 |
| --- | --- |
| app DB(Flyway V32) → export | 요청 6, 시도 6 |
| blockchain-service Flyway V1~V5 로 만든 빈 DB → import | 성공, 시퀀스 106·206 |
| 같은 import 재실행 | `Blockchain target tables must be empty before import` 로 중단 |
| Target 재-export 후 `cmp` | 두 CSV 모두 바이트 일치 |
| final attempt 불일치 쿼리 | 0 |
| 교체 시도 자기 참조(203→204) | 보존 |
| 기동 뒤 `GET /internal/v1/requests/reward:accrued:<지갑>` | 이관된 CONFIRMED·txHash·blockNumber 그대로 |
| 새 요청 | id 107 — 이관된 ID 와 겹치지 않음 |

- 표본의 `canonical_payload` 는 손으로 지은 값이라, 이관된 청구를 같은 값으로 다시 보내면 409(다른 payload)가 났다. 실제 데이터는 같은 코드가 만든 payload 라 바이트 그대로 옮겨지면(위 `cmp`) 재전송이 멱등하게 기존 요청을 돌려받는다. 표본을 고칠 때는 `payload_hash = sha256(canonical_payload)` 이고 형식은 `SESSION_REWARD|v1|<claimId>|<소문자 지갑>|<쌍 수>` 같은 실제 형식을 쓴다.
- `app` 의 V31(`reward_dispatched_at`)은 기존 투표·게임 청구를 "보냄"으로 채운다. 이관 전 청구는 모두 app DB 의 `blockchain_requests` 에 있으므로 이 이관으로 넘어가고, 원격 재전송 worker 가 다시 보내지 않는다.

이 절차는 데이터 이관 준비와 검산 방법이다. `app`의 `modules:blockchain` 빌드 의존 제거 및 분리 상태의 보상·작품 등록 통합 검증까지 완료됐다는 의미는 아니다.
