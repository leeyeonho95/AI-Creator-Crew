# Blockchain DB 분리 시 데이터 이관

이 문서는 기존 `app` DB의 `blockchain_requests`와 `blockchain_transaction_attempts`를 Blockchain Service 전용 DB로 **한 번** 옮기는 절차다. 스크립트 작성 자체는 DB를 변경하지 않는다. 실제 실행은 Infra 담당자와 점검 시간을 합의한 뒤 백업·복구 권한이 있는 사람이 수행한다. 요청, 지갑 주소, 거래 해시가 CSV에 들어가므로 파일을 저장소에 넣지 않는다.

## 선행 조건

1. 기존 DB를 백업하고 복구 가능한지 확인한다. 모든 Blockchain 요청 생성·제출·영수증 polling과 이를 호출하는 `app` API를 멈춘다. 두 CSV를 별도 명령으로 내보내므로 이 기간에는 **새 요청과 attempt가 전혀 기록되면 안 된다**.
2. 새 전용 DB에 `services/blockchain-service`의 Flyway V1~V4를 적용한다. `blockchain_requests`, `blockchain_transaction_attempts`, `work_registration_confirmation_outbox`가 모두 비어 있어야 한다. Blockchain Service의 제출 worker는 아직 켜지 않는다.
3. Source와 Target이 서로 다른 DB/schema인지 확인한다. Target에 `users`, `artworks` 등 `app` 소유 테이블이 함께 있으면 분리된 DB라고 판정하지 않는다.
4. `psql`과 PostgreSQL 접근 권한이 필요하다. 아래 `service=aicc_app_source`와 `service=aicc_blockchain_target`은 예시 libpq service 이름이다. 비밀번호는 저장소나 명령줄에 넣지 말고 제한된 권한의 `PGSERVICEFILE`·`PGPASSFILE` 등으로 공급한다.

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

두 `cmp`가 모두 0으로 끝나야 한다. 이후 Target의 `flyway_schema_history`에서 V1~V4 성공 여부와 다음 쿼리를 확인한다.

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

이 절차는 데이터 이관 준비와 검산 방법이다. `app`의 `modules:blockchain` 빌드 의존 제거 및 분리 상태의 보상·작품 등록 통합 검증까지 완료됐다는 의미는 아니다.
