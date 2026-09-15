# 시즌 검증 CLI (S15P21A302-162)

봉인된 시즌이 **정말 그때 그 경기 로그인지** 를 누구나 혼자 확인하는 도구다.

```bash
node verify.js --style 3 --season 1 --csv ./season_3_202609.csv
```

## 왜 CLI 를 먼저 만드나

검증 화면(SC-28)이 최종 산출물이지만, 계산이 맞는지를 화면 코드와 섞어서 확인하면
"값이 틀린 건지 화면이 틀린 건지" 를 가릴 수 없다. 여기서 계산이 맞는 걸 확인해 두면
화면은 같은 계산을 붙이는 일만 남는다.

## 무엇을 대조하나

체인에서 읽은 봉인값과, 손에 든 CSV 로 다시 계산한 값을 나란히 놓는다.

| 항목 | 다시 계산하는 방법 |
| --- | --- |
| `datasetRoot` | 경기 로그 전체의 머클루트 |
| `eloParamsHash` | `elo-params.json` + `elo-table.json` 의 sha256 |
| `matchCount` | CSV 행 수 |
| `workCount` | 등장한 서로 다른 작품 수 |
| `rankingHash` | 최종 순위를 정해진 규칙으로 직렬화한 값의 keccak256 |

**우리 API 를 한 번도 부르지 않는다.** 봉인값은 공개 RPC 에서 직접 읽고, 경기 로그는
손에 들고 있는 파일이다. 우리를 믿지 않는 사람이 같은 명령으로 같은 결과를 얻는 것이
이 화면의 존재 이유다 — 우리 서버가 답을 주면 그 전제가 무너진다.

## 옵션

```
--style <n>        스타일 id
--season <n>       시즌 번호 (캘린더가 아니라 스타일별 순번)
--csv <경로>       경기 로그 CSV
--address <0x..>   SeasonRegistry 주소. 생략하면 deployments/ssafy.json
--rpc <url>        기본값 https://rpc.ssafy-blockchain.com
--dry-run          체인을 읽지 않고 CSV 계산값만 출력 (봉인 전 확인용)
--show-ranking     순위 해시의 원문 출력 (불일치 원인 추적용)
--json             표 대신 JSON

종료 코드   0 전부 일치 · 1 불일치 · 2 실행 오류
```

봉인 전에는 `--dry-run` 으로 **무엇을 봉인할지** 를 먼저 확인한다. 봉인은 되돌릴 수
없어서, 틀린 값을 넣으면 그 시즌은 영구히 검증이 안 되는 상태가 된다.

```bash
node verify.js --dry-run --csv ./season_3_202609.csv
```

## 계산 코드를 여기서 새로 쓰지 않는다

```
머클   03_Chain/listener/src/merkle.js        그대로 require
Elo    03_Chain/contracts/elo/lib/elo.js      그대로 require
```

사본을 만들면 한쪽만 고쳤을 때 **검증 화면이 멀쩡한 시즌을 두고 불일치를 띄운다.**
코드는 정상인데 화면이 거짓말을 하는 상태라 알아채기가 가장 어렵다. 프론트의
`merkle.crosscheck.test.ts` 가 같은 취지다.

`test/recompute.test.js` 가 `contracts/elo/fixtures/elo-golden.json` 과 레이팅
60건을 대조한다. **이 테스트가 깨졌을 때 기대값을 새 결과로 덮어쓰면 안 된다.**
계산 규칙이 바뀌면 이미 봉인된 과거 시즌의 검증이 영구히 깨진다 — 깨진 쪽은 항상 코드다.

## ★ 함정 세 개

### 1. 정렬 기준이 둘이다

```
머클루트   match_id ASC
Elo       voted_at ASC, match_id ASC      ← elo-params.json 의 matchOrder
```

Elo 는 순서에 의존한다. K 계수가 "그 작품의 이전 경기 수" 로 정해지므로 순서가 바뀌면
최종 레이팅이 달라진다. 머클은 순서가 루트를 정하지만 계산 자체는 순서와 무관하다.
같은 배열을 그대로 두 곳에 넘기면 레이팅이 틀어진다.

### 2. `choice` 정규화는 한 곳에서만

DB 의 `choice` 는 화면에 보인 좌/우 기준이다. 작은 id 를 `work_a` 로 재배치할 때
`choice` 를 함께 뒤집지 않으면 절반 가까운 경기의 승자가 반대가 된다.

**이 변환은 `merkle.js` 의 `normalizeMatch` 한 곳에서만 한다.** CSV 파서는 원본을
그대로 읽는다 — 두 곳에서 뒤집으면 두 번 뒤집혀 원래대로 돌아간다. 정규화는 멱등이라
CSV 가 이미 정규화돼 있어도 안전하다.

### 3. `eloParamsHash` 는 keccak256 이 아니라 sha256

온체인 값과 대조하는 해시인데 EVM 관례를 따르지 않는다. 이 해시는 컨트랙트 안에서
계산되지 않고 밖에서 만들어 넣기만 하므로 EVM 해시일 필요가 없고, `gen-golden-fixture.js`
가 처음부터 sha256 으로 만들어 둔 값이다. **keccak 으로 "고치면" 봉인된 시즌의 검증이
전부 깨진다.**

## rankingHash 규칙 — 2026-09-15 신규 정의, 팀 확인 필요

`SeasonRegistry` 에 필드는 처음부터 있었지만 **계산 규칙이 어디에도 없었다.** 컨트랙트
주석은 "최종 순위 결과 해시(배열 원문 아님)" 라고만 한다. 규칙이 없으면 검증 화면이
이 값을 대조할 수 없어서 여기서 정했다.

```
대상    랭킹 노출 작품만 (경기 20회 이상, elo-params.json 의 rankingThreshold)
정렬    ratingMilli 내림차순, 같으면 workId 오름차순
직렬화  "workId:ratingMilli" 를 줄바꿈으로 연결한 UTF-8 문자열
해시    keccak256
```

넣지 않은 것과 그 이유:

- **순위 번호** — 동점 처리 방식이 바뀌면 해시가 바뀐다
- **작품 제목·창작자** — 바뀔 수 있고, 바뀌면 과거 시즌 검증이 깨진다
- **부동소수** — `ratingMilli` 는 1/1000 단위 정수다. 실수로 다루면 환경마다 달라진다

**한 번 봉인되면 바꿀 수 없다.** 다른 의견이 있으면 첫 봉인 전에 말해 주세요.

## 지금 바로 돌려볼 수 있다 — 데모 시즌

싸피 체인에 데모 시즌이 봉인돼 있다. 백엔드 API 없이 종단 실행이 된다.

```bash
cd 03_Chain/verify && npm install
node verify.js --style 255 --season 9999 --csv test/fixtures/golden.csv
```

```
경기 로그 머클루트   0xe20cb4c2…b70da136   0xe20cb4c2…b70da136   ✅
Elo 파라미터 해시    0x910e7c0b…c6d821c6   0x910e7c0b…c6d821c6   ✅
경기 수            1000                  1000                  ✅
작품 수            60                    60                    ✅
최종 순위 해시       0x13921357…ddab9aee   0x13921357…ddab9aee   ✅
```

경기 한 건의 승자만 뒤집어서 다시 돌리면 **머클루트와 순위 해시가 함께 어긋난다.**
경기 수·작품 수는 그대로라 그 둘만 보는 검사는 이 변조를 못 잡는다.

봉인 정보:

```
styleId 255 · seasonNo 9999      둘 다 실제 범위 밖이다. 스타일은 8종이고(스펙 419)
                                 시즌은 달력 월마다 1씩 오른다
tx    0x4c59fc77…f74d6793        블록 11277122, 2026-09-15 12:49:55 KST
```

진짜 스타일의 이력에 가짜 시즌을 끼워 넣지 않으려고 범위 밖 번호를 썼다.
`SeasonSealed` 이벤트를 `styleId` 로 긁으면 실제 스타일의 목록에 데모가 섞여 보인다.

봉인 스크립트는 `scripts/seal-demo-season.js` 다. 기본이 dry-run 이고 `--send` 를
붙여야 트랜잭션을 보낸다 — 봉인은 되돌릴 수 없어서 실수로 나가면 안 된다.

## 아직 안 된 것

- `matches.csv` 를 주는 백엔드 API 3종이 아직 없다 (`백엔드_검증_요청.md` §2).
  그때까지는 위 데모 시즌으로만 종단 확인이 된다
- 작품별 개별 증명(머클 프루프)과 전체 대조 화면은 다음 단계다
