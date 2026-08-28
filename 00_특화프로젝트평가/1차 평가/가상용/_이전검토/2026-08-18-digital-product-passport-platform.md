# 제조 공급망 디지털 제품 여권(DPP) 플랫폼 — 설계 문서

> **프로젝트명(가칭)**: PassChain
> **작성일**: 2026-08-18
> **문서 상태**: 설계 확정 대기
> **기간**: 6주 / SSAFY 특화·공통 프로젝트
> **이전 문서**: `2026-08-13-supply-chain-quality-ledger.md` — 재료는 계승하되 중심축을 규제 대응으로 이동

---

## 목차

1. [한 줄 정의](#1-한-줄-정의)
2. [규제 배경 — 이 프로젝트의 명분](#2-규제-배경--이-프로젝트의-명분)
3. [문제 정의](#3-문제-정의)
4. [기술 축이 필연이 되는 구조](#4-기술-축이-필연이-되는-구조)
5. [데이터 전략](#5-데이터-전략)
6. [시스템 아키텍처](#6-시스템-아키텍처)
7. [여권 데이터 모델](#7-여권-데이터-모델)
8. [식별자 체계 (GS1 Digital Link)](#8-식별자-체계-gs1-digital-link)
9. [온톨로지 설계 — 이 프로젝트의 중심](#9-온톨로지-설계--이-프로젝트의-중심)
10. [접근 권한 계층과 머클 트리 검증](#10-접근-권한-계층과-머클-트리-검증)
11. [스마트컨트랙트 설계](#11-스마트컨트랙트-설계)
12. [탄소발자국 누적 계산](#12-탄소발자국-누적-계산)
13. [예측 모델](#13-예측-모델)
14. [API 명세](#14-api-명세)
15. [화면 명세](#15-화면-명세)
16. [기술 스택](#16-기술-스택)
17. [6주 일정과 역할 분담](#17-6주-일정과-역할-분담)
18. [검증 가능한 성공 기준](#18-검증-가능한-성공-기준)
19. [리스크와 대응](#19-리스크와-대응)
20. [데모 시나리오](#20-데모-시나리오)
21. [범위 밖 (YAGNI)](#21-범위-밖-yagni)

---

## 1. 한 줄 정의

> 공급망에 속한 여러 회사가 **각자 다른 형식으로 보유한 공정 데이터를 표준 스키마로 통합**하여 EU 디지털 제품 여권을 자동 생성하고, 그 데이터가 **위변조되지 않았음을 암호학적으로 증명**하며, 불량 발생 시 **원인을 역추적**하는 플랫폼.

### 세 문장으로

1. 2027년부터 EU에 제품을 팔려면 디지털 여권이 의무인데, 여권 항목을 **한 회사가 채울 수 없다.**
2. 공급망 전체가 나눠 채워야 하는데, **회사마다 데이터 형식이 다르고 서로를 믿지 못한다.**
3. 우리는 그 여권을 **자동으로 채우고, 표준화하고, 검증 가능하게** 만든다.

---

## 2. 규제 배경 — 이 프로젝트의 명분

### 2.1 타임라인 (사실 확인 완료)

| 시점 | 내용 |
|---|---|
| 2024-07-18 | **ESPR**(에코디자인 규정) 발효 |
| 2025-03 | CIRPASS-2, **EU DPP Core Ontology 요구사항** 발표 — 섹터 파일럿의 사실상 표준 |
| 2026-01 | 섬유 부문 위임법 공표 |
| **2026-07-19** | EU 집행위, **DPP 고유식별자 저장 디지털 레지스트리** 구축 기한 |
| **2027-02-18** | **배터리 여권 의무화** — 2kWh 초과 산업용·EV·LMT 배터리 |
| 2027-07 | 섬유 부문 위임법 발효 예상 |
| 2028~2030 | 가구(2028), 전자·화학·건설자재·타이어(2029~2030) 순차 확대 |

> **현재 2026년 8월. 배터리 여권 의무화까지 약 6개월 남았습니다.**
> 발표에서 이 문장 하나로 "왜 지금 이걸 만드는가"가 해결됩니다.

### 2.2 여권에 들어가는 것

배터리 여권 기준 **약 100개 데이터 포인트**:

| 범주 | 예시 항목 |
|---|---|
| 식별 | 제품 ID, 제조사, 모델, 제조일자 |
| 소재 | 소재 구성, 원산지, 유해물질 함량 |
| **환경** | **탄소발자국(cradle-to-gate)**, 재활용 원료 비율 |
| 성능 | 정격 용량, 내구성, State of Health |
| **공급망** | **공급망 실사 정보, 공정 이력** |
| 사용·폐기 | 수리 가능성, 재활용 방법, 폐기 지침 |

**핵심**: 소재 원산지는 소재사만 알고, 공정 이력은 가공사만 알고, 성능 데이터는 완성품 검사사만 안다. **구조적으로 한 회사가 채울 수 없다.**

### 2.3 접근 권한이 계층으로 나뉜다

규제는 **누가 무엇을 볼 수 있는지**를 계층으로 규정한다. 이것이 우리 설계의 핵심 제약이자 기회다.

| 계층 | 볼 수 있는 것 |
|---|---|
| **일반 공중** | 모델명, 제조사, 탄소발자국 총량, 재활용 방법 |
| **경제 주체** (수리업자·재활용업자 등) | + 소재 구성, 공정 요약, 부품 계보 |
| **관할 당국** | + 전체 공정 데이터, 공급망 실사 기록, 원본 증빙 |

> 이 계층 구조 때문에 **"전체를 공개하지 않고도 부분만으로 진위를 증명하는"** 메커니즘이 필요해진다.
> → 10장 머클 트리 설계의 근거.

### 2.4 식별자 표준

**GS1 Digital Link**가 ESPR에서 유효한 식별자 패턴으로 명시적으로 인정된다. GTIN을 URL로 인코딩하고, QR 코드를 스캔하면 리졸버를 거쳐 여권 레코드로 도달한다. 배터리 등 고가품은 **시리얼 GTIN**으로 개별 제품 단위까지 식별한다.

---

## 3. 문제 정의

### 3.1 회사들이 실제로 데이터를 공유하는가

**공유는 한다. 그러나 "하나의 기록"을 공유하지는 않는다.**

| 현재 방식 | 실제 모습 | 문제 |
|---|---|---|
| 문서 제출 | 성적서 PDF·엑셀 이메일 송부 | 언제든 수정 가능. 위조 발생 지점 |
| 원청 포털 | 대기업이 포털 운영, 협력사 업로드 | 원청 소유 중앙 DB. 협력사는 신뢰 못 함 |
| 공동 원장 | 거의 없음 | — |

**규제가 이 상태를 강제로 바꾸는 중이다.** 100개 항목을 채우려면 공급망 전체가 하나의 기록에 기여해야 한다.

### 3.2 정직하게 알아야 할 실패 사례

머스크·IBM의 해운 블록체인 **TradeLens는 2023년 1분기에 종료**됐다. 원인은 기술이 아니라 **참여자 확보 실패, 인센티브 부재, 거버넌스 문제**였다. 경쟁 선사들이 머스크가 주도하는 플랫폼 참여를 꺼렸다.

| 접근 | 결과 |
|---|---|
| **자발적 참여** 기반 (TradeLens) | 실패 |
| **규제·구매력 강제** 기반 (배터리 여권 등) | 생존 |

> **우리 프로젝트가 규제를 중심축으로 삼는 이유가 이것이다.** 자발적 협력을 전제하지 않는다.

### 3.3 우리가 푸는 세 가지 문제

| # | 문제 | 해결 |
|---|---|---|
| P1 | **스키마 파편화** — 회사마다 용어·단위·형식이 다름 | 온톨로지 기반 표준 매핑 |
| P2 | **상호 불신** — 남이 채운 값을 믿을 수 없음 | 머클 루트 앵커링 + 부분 검증 |
| P3 | **역추적 불가** — 불량 원인·리콜 범위를 모름 | 계보 그래프 탐색 |

---

## 4. 기술 축이 필연이 되는 구조

이전 설계에서 온톨로지는 "곁들이는" 요소였다. **이번 설계에서는 중심이다.**

| 기술 | 왜 필요한가 | 비중 |
|---|---|---|
| **온톨로지·지식그래프** | 100개 항목을 4개 회사가 각자 형식으로 채움 → 표준 스키마 정렬 없이는 여권 생성 자체가 불가능. CIRPASS-2도 **Core Ontology**를 요구사항으로 발표 | **35%** |
| **빅데이터(분산)** | 탄소발자국은 공급망 전체 공정 데이터 집계 필요. 원천 데이터 14.3GB | **30%** |
| **백엔드·프론트** | 여권 조회·권한 계층·QR | 20% |
| **블록체인** | 각 사가 채운 값의 진위 증명 (규제가 요구하는 검증 가능성) | **10%** |
| **예측 모델** | State of Health·불량 위험도 등 여권 항목 산출 | 5% |

> **블록체인이 간판에서 내려왔다.** 프로젝트 이름과 발표 오프닝에 블록체인이 등장하지 않는다. "규제 대응 플랫폼"이 간판이고, 블록체인은 그 안의 신뢰 모듈이다.

---

## 5. 데이터 전략

### 5.1 메인 — Bosch Production Line Performance

| 항목 | 스펙 |
|---|---|
| 출처 | Kaggle (2016), 실제 **Bosch 자동차 부품** 생산라인 |
| 규모 | 14.3GB, 제품 1,184,687개 |
| 구조 | 생산라인 4개(L0~L3) × 스테이션 51개 |
| 컬럼 규칙 | `L0_S0_F0` = Line 0, Station 0, Feature 0 |
| 라인별 피처 | L0:168, L1:513, L2:42, L3:245 |
| 파일 | `train_numeric.csv`, `train_date.csv`(스테이션 통과 시각), `train_categorical.csv` |
| 라벨 | `Response` (불량률 약 0.6%) |
| 결측 | 미통과 스테이션은 NaN → 제품마다 공정 경로가 다름 |

**Bosch는 실제 자동차 부품 제조사다.** ESPR 로드맵에 타이어·전자부품이 포함되므로 "자동차 부품 여권"이라는 프레이밍이 자연스럽다.

### 5.2 조직 재매핑

| Bosch 라인 | 조직 | 역할 | 여권 기여 항목 |
|---|---|---|---|
| L0 | **A사** | 소재·전처리 | 소재 구성, 원산지, 소재 탄소 |
| L1 | **B사** | 성형·가공 | 공정 이력, 가공 에너지 |
| L2 | **C사** | 조립 | 부품 계보, 조립 이력 |
| L3 | **D사** | 최종검사 | 성능, 내구성, 최종 판정 |

> **각 회사가 여권의 서로 다른 부분을 채운다.** 이 배정이 "한 회사가 못 채운다"는 명제를 데이터로 증명한다.

### 5.3 배치 생성 규칙

Bosch에는 배치 개념이 없으므로 정의한다.

```
배치 = (라인, 시간 윈도우) 로 묶인 제품 집합
```

- 기준 시각: `train_date.csv`의 해당 라인 최초 스테이션 진입 시각
- 목표 크기: 배치당 제품 **50~200개** (W1 실측 후 확정)
- 배치 ID: `{조직}-{라인}-{윈도우인덱스}` 예) `B-L1-004217`
- 배치 불량률 = 배치 내 `Response=1` 비율

> Bosch의 date 값은 절대 시각이 아니라 정규화된 상대 수치다. 표시용 절대 시각 변환 함수를 둔다 (기준일 2026-01-01 + 상대값 × 스케일).

### 5.4 계보 링크

제품 `Id` 하나는 L0→L1→L2→L3 배치를 하나씩 통과한다. 배치 단위 부모는 다대다가 된다.

```
B-L1-004217 의 부모 = { 이 배치의 제품들이 L0에서 소속됐던 배치들 }
```

- 시간 윈도우 정렬로 직전 라인의 인접 배치 **2~5개**로 수렴 예상 (W1 검증 항목)
- 온체인 부모 상한 **8개**, 초과분은 `parentsHash`로 무결성 유지

### 5.5 보조 — KAMP 사출성형

| 항목 | 내용 |
|---|---|
| 출처 | [KAMP](https://www.kamp-ai.kr/) (중기부, 회원가입 후 무료) |
| 용도 | **B사 데이터 소스의 일부를 대체** |
| 목적 | **온톨로지 매핑 데모의 진정성** |

Bosch 컬럼은 익명화되어 `L1_S24_F1578`이 물리적으로 무엇인지 알 수 없다. 이 상태로는 "서로 다른 용어를 정렬한다"는 시연이 공허하다. KAMP는 컬럼명이 한글로 명확하므로(`사출온도`, `금형온도_1`), 접붙이면 **실제로 출처와 스키마가 다른 두 데이터를 통합**하는 시연이 가능해진다.

> **온톨로지가 중심축이 된 이상, KAMP 접붙이기는 선택이 아니라 필수다.** 이전 문서에서는 "여유 있으면"이었으나 이번엔 W3 필수 항목으로 승격한다.

### 5.6 우리가 정의하는 것 (숨기지 않음)

| 실제 데이터 | 우리가 정의 |
|---|---|
| 센서 측정값, 공정 경로, 타임스탬프, 불량 라벨 | 조직 경계 (라인 → 회사) |
| 스테이션 간 순차 흐름 | 배치 묶음 규칙 |
| — | 여권 항목 매핑 (어느 측정값이 어느 여권 항목인지) |
| — | 탄소 배출 원단위 (공개 통계 기반 가정값) |
| — | 위변조 시나리오 (데모 시 라이브 생성) |

---

## 6. 시스템 아키텍처

```
┌──────────────────────────────────────────────────────────────┐
│  이종 데이터 소스                                              │
│  Bosch CSV (익명 컬럼)        KAMP CSV (한글 컬럼)             │
└──────────────┬──────────────────────────┬────────────────────┘
               │                          │
               ▼                          ▼
       ┌──────────────────────────────────────────┐
       │  Replayer — 타임스탬프 순 배속 재생        │
       └──────────────┬───────────────────────────┘
                      ▼
       ┌──────────────────────────────────────────┐
       │  Kafka   토픽: org.a / org.b / org.c / org.d │
       └──────────────┬───────────────────────────┘
                      ▼
       ┌──────────────────────────────────────────┐
       │  Spark Structured Streaming              │
       │  ① 윈도우 집계 → 배치 형성                 │
       │  ② ★ 온톨로지 매핑 (원시용어 → 표준개념)   │
       │  ③ 여권 항목 산출                          │
       │  ④ 탄소발자국 누적 (부모 승계)             │
       │  ⑤ 위험도 예측                             │
       │  ⑥ 여권 조각(Passport Fragment) 생성       │
       └───┬──────────────┬──────────────┬─────────┘
           ▼              ▼              ▼
   ┌────────────┐  ┌────────────┐  ┌──────────────┐
   │PostgreSQL  │  │  Neo4j     │  │ Anchor Queue │
   │여권 조각    │  │온톨로지     │  └──────┬───────┘
   │+ 필드 가시성│  │+ 계보 그래프│         ▼
   └─────┬──────┘  └─────┬──────┘  ┌──────────────┐
         │               │         │Anchor Worker │
         │               │         │머클 트리 구성 │
         │               │         │→ 루트 앵커링  │
         │               │         └──────┬───────┘
         │               │                ▼
         │               │        ┌────────────────┐
         │               │        │PassportLedger  │
         │               │        │.sol            │
         │               │        └────────┬───────┘
         └───────────────┴─────────────────┘
                         ▼
              ┌─────────────────────────┐
              │ FastAPI                 │
              │ · 여권 조립 (조각 병합)   │
              │ · 권한 계층 필터링        │
              │ · 머클 증명 생성          │
              │ · 계보 질의              │
              └───────────┬─────────────┘
                          ▼
              ┌─────────────────────────┐
              │ React                   │
              │ QR → 여권 뷰어           │
              │ + 관리 대시보드           │
              └─────────────────────────┘
```

### 설계 원칙 4가지

**원칙 1 — 여권은 "조각"으로 만들어져 "조립"된다**
각 조직은 자기가 아는 항목만 채운 **Passport Fragment**를 생성한다. 완성된 여권은 조각들을 조립한 결과이며, 어느 조각이 비었는지가 곧 규제 미충족 상태다.

**원칙 2 — 온체인에는 머클 루트만 올린다**
전체 여권 문서가 아니라 필드 단위 머클 트리의 루트만 기록한다. 이로써 **일부 필드만 공개하고도 진위 증명이 가능**해진다 (권한 계층 요구사항 충족).

**원칙 3 — 탐색은 그래프, 검증은 체인**
역추적·탄소 누적은 Neo4j가 수행하고, 결과의 무결성은 온체인 루트로 검증한다. 온체인 그래프 순회는 하지 않는다.

**원칙 4 — 표준 개념으로만 질의한다**
백엔드·프론트는 원시 컬럼명을 절대 모른다. 오직 표준 개념(`MoldTemperature` 등)으로만 접근한다. 새 데이터 소스가 붙어도 매핑만 추가하면 된다.

---

## 7. 여권 데이터 모델

### 7.1 Passport Fragment (조직별 기여 단위)

```json
{
  "schemaVersion": "1.0",
  "fragmentId": "B-L1-004217",
  "productIdRange": { "from": 912001, "to": 912128 },
  "contributor": {
    "org": "B사",
    "stage": "Molding",
    "did": "did:example:orgB"
  },
  "window": { "startTick": "412.3400", "endTick": "412.8900" },
  "claims": [
    {
      "concept": "MoldTemperature",
      "value": "232.4000",
      "unit": "Cel",
      "method": "mean",
      "visibility": "operator",
      "sourceTerm": "L1_S24_F1578",
      "sourceSystem": "Bosch"
    },
    {
      "concept": "ProcessCarbonFootprint",
      "value": "1.8400",
      "unit": "kgCO2e",
      "method": "estimated",
      "visibility": "public",
      "sourceTerm": "derived",
      "sourceSystem": "computed"
    },
    {
      "concept": "DefectRate",
      "value": "0.0078",
      "unit": "ratio",
      "method": "measured",
      "visibility": "authority",
      "sourceTerm": "Response",
      "sourceSystem": "Bosch"
    }
  ],
  "parents": ["A-L0-002104", "A-L0-002105"],
  "parentsHash": "0x4b1e...",
  "merkleRoot": "0x7a3f...",
  "createdAt": "2026-03-14T09:22:41Z"
}
```

**핵심 설계**: 모든 값이 `claim` 객체다. `concept`(표준 개념), `visibility`(권한 계층), `sourceTerm`(원시 용어 추적)을 항상 함께 갖는다. 이 구조가 온톨로지·권한·검증을 동시에 지탱한다.

### 7.2 정규화(canonical) 규칙

해시가 재현되지 않으면 시스템 전체가 무너진다. **강제 규칙**:

| 규칙 | 이유 |
|---|---|
| JSON 키 **사전순 정렬** | 키 순서가 바뀌면 해시가 달라짐 |
| **모든 수치를 고정 소수점 문자열** (`"232.4000"`) | 부동소수점 직렬화는 언어·버전마다 다름. **최대 함정** |
| compact 직렬화 (`separators=(',',':')`) | 포맷 차이 제거 |
| UTF-8, 이스케이프 최소화 | 인코딩 차이 제거 |
| 해시: **keccak256** | Solidity와 일치 |
| 단위: **UN/CEFACT 코드** (`Cel`, `KGM`, `ratio`) | 단위 표기 혼선 차단 |

> `common/canonical.py` **단 하나에만** 구현하고, 생성·검증·머클 구성이 모두 이 함수를 호출한다. 중복 구현 금지.

### 7.3 PostgreSQL 스키마

```sql
-- 조직이 기여한 여권 조각
CREATE TABLE fragment (
    fragment_id     VARCHAR(32) PRIMARY KEY,
    org             VARCHAR(16)   NOT NULL,
    stage           SMALLINT      NOT NULL,
    product_from    BIGINT        NOT NULL,
    product_to      BIGINT        NOT NULL,
    window_start    NUMERIC(12,4) NOT NULL,
    window_end      NUMERIC(12,4) NOT NULL,
    document        JSONB         NOT NULL,   -- 조각 원본
    merkle_root     CHAR(66)      NOT NULL,
    parents_hash    CHAR(66)      NOT NULL,
    tx_hash         CHAR(66),
    block_number    BIGINT,
    anchored_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- 개별 claim (권한 필터링·머클 리프 단위)
CREATE TABLE claim (
    fragment_id     VARCHAR(32) REFERENCES fragment(fragment_id),
    leaf_index      SMALLINT      NOT NULL,   -- 머클 리프 순서 (고정)
    concept         VARCHAR(64)   NOT NULL,
    value           VARCHAR(64)   NOT NULL,
    unit            VARCHAR(16)   NOT NULL,
    method          VARCHAR(16)   NOT NULL,
    visibility      VARCHAR(16)   NOT NULL,   -- public | operator | authority
    source_term     VARCHAR(64),
    source_system   VARCHAR(16),
    PRIMARY KEY (fragment_id, leaf_index)
);

CREATE TABLE fragment_parent (
    fragment_id     VARCHAR(32) REFERENCES fragment(fragment_id),
    parent_id       VARCHAR(32) REFERENCES fragment(fragment_id),
    contrib_count   INT     NOT NULL,
    on_chain        BOOLEAN NOT NULL,
    PRIMARY KEY (fragment_id, parent_id)
);

CREATE TABLE product (
    product_id      BIGINT PRIMARY KEY,
    gtin            CHAR(14) NOT NULL,
    serial          VARCHAR(32) NOT NULL,
    l0_fragment     VARCHAR(32),
    l1_fragment     VARCHAR(32),
    l2_fragment     VARCHAR(32),
    l3_fragment     VARCHAR(32),
    is_defect       BOOLEAN NOT NULL,
    UNIQUE (gtin, serial)
);

CREATE INDEX idx_claim_concept ON claim(concept);
CREATE INDEX idx_claim_vis     ON claim(visibility);
CREATE INDEX idx_frag_stage    ON fragment(stage);
```

> `leaf_index`는 **절대 변하면 안 된다.** 머클 증명의 경로가 인덱스에 의존한다. claim 순서는 `concept` 사전순으로 고정한다.

---

## 8. 식별자 체계 (GS1 Digital Link)

### 8.1 형식

```
https://dpp.passchain.dev/01/{GTIN-14}/21/{serial}
                          └─┬─┘        └┬┘
                          GTIN         시리얼 번호
```

예: `https://dpp.passchain.dev/01/08801234567890/21/912045`

- `01` = GTIN 응용식별자
- `21` = 시리얼 번호 응용식별자
- 이 URL을 **QR 코드로 인코딩** → 스캔하면 여권 뷰어로 직행

### 8.2 왜 이렇게 하나

| 이유 | 설명 |
|---|---|
| 규제 정합 | GS1 Digital Link가 ESPR에서 유효한 식별자 패턴으로 인정됨 |
| 시연 효과 | **심사위원 휴대폰으로 QR을 찍으면 여권이 뜬다** |
| 확장성 | 시리얼 GTIN으로 개별 제품 단위 식별 (배터리·고가품 요구사항) |

### 8.3 구현

- Bosch `Id` → 시리얼로 매핑, GTIN은 데모용 고정값
- QR 생성: `qrcode` (Python) / 프론트에서는 `qrcode.react`
- 리졸버: FastAPI가 `/01/{gtin}/21/{serial}` 경로를 여권 뷰어로 라우팅

---

## 9. 온톨로지 설계 — 이 프로젝트의 중심

> CIRPASS-2는 2025년 3월 **EU DPP Core Ontology 요구사항**을 발표했고, 이는 섬유·전자·타이어·건설 섹터 파일럿의 사실상 상호운용 기준이다.
> **온톨로지는 우리가 억지로 넣은 요소가 아니라, 규제 생태계가 명시적으로 요구하는 것이다.**

### 9.1 클래스 정의

```
Organization        공급망 참여 조직
ProcessStage        공정 단계 (소재/가공/조립/검사)
Batch               배치 (= Passport Fragment 단위)
Product             개별 제품
Concept             표준 품질·환경 개념   ← 매핑의 목적지
SourceTerm          원시 용어             ← 매핑의 출발점
Claim               개념에 대한 측정·산출 값
Unit                단위 (UN/CEFACT)
PassportSection     여권 섹션 (식별/소재/환경/성능/공급망/폐기)
```

### 9.2 관계

```cypher
(:Organization)-[:OPERATES]->(:ProcessStage)
(:Batch)-[:PRODUCED_BY]->(:Organization)
(:Batch)-[:DERIVED_FROM {contribCount}]->(:Batch)     // 계보
(:Batch)-[:CONTAINS]->(:Product)
(:Batch)-[:ASSERTS]->(:Claim)
(:Claim)-[:ABOUT]->(:Concept)
(:Claim)-[:MEASURED_IN]->(:Unit)
(:SourceTerm)-[:MAPS_TO {confidence, transform}]->(:Concept)
(:Concept)-[:BELONGS_TO]->(:PassportSection)
(:Concept)-[:BROADER]->(:Concept)                      // 개념 계층
```

### 9.3 용어 매핑 — 온톨로지가 실제로 일하는 지점

| 출처 | 원시 용어 | 표준 개념 | 변환 |
|---|---|---|---|
| Bosch | `L1_S24_F1578` | `MoldTemperature` | identity |
| KAMP | `사출온도` | `MoldTemperature` | identity |
| KAMP | `금형온도_1` | `MoldTemperature` | identity |
| KAMP | `사출온도(℉)` | `MoldTemperature` | `(x-32)*5/9` |
| Bosch | `L0_S1_F28` | `MaterialViscosity` | identity |
| KAMP | `사이클타임` | `CycleTime` | identity |

```cypher
(:SourceTerm {raw:"사출온도", system:"KAMP"})
    -[:MAPS_TO {confidence:1.0, transform:"identity"}]->
(:Concept {id:"MoldTemperature", label:"금형 온도", section:"Performance"})

(:SourceTerm {raw:"L1_S24_F1578", system:"Bosch"})
    -[:MAPS_TO {confidence:0.8, transform:"identity"}]->
(:Concept {id:"MoldTemperature"})
```

> **단위 변환까지 매핑에 포함한다.** 이것이 "이름만 바꾸는 사전"과 진짜 온톨로지를 가르는 지점이다.
>
> Bosch 컬럼은 익명화되어 실제 물리 의미를 알 수 없으므로 **매핑 대상 컬럼은 우리가 지정하고 `confidence`를 낮춘다.** 이 사실을 문서와 발표에서 밝힌다. 숨기면 질문받았을 때 무너진다.

### 9.4 여권 완성도 검증 (SHACL 스타일)

**온톨로지가 검증까지 수행한다.** 이것이 화면의 핵심 요소가 된다.

```yaml
PassportShape:
  targetClass: Product
  required:
    - concept: ProductIdentifier   section: Identification  minCount: 1
    - concept: Manufacturer        section: Identification  minCount: 1
    - concept: MaterialComposition section: Material        minCount: 1
    - concept: CarbonFootprint     section: Environment     minCount: 1
    - concept: RecycledContent     section: Environment     minCount: 1
    - concept: SupplyChainDueDiligence section: SupplyChain minCount: 1
  constraints:
    - concept: CarbonFootprint     unit: KGM   min: 0
    - concept: RecycledContent     unit: ratio min: 0  max: 1
```

산출물:
```json
{
  "productId": 912045,
  "completeness": 0.86,
  "sections": {
    "Identification": 1.0, "Material": 1.0, "Environment": 0.75,
    "Performance": 1.0, "SupplyChain": 0.5, "EndOfLife": 0.6
  },
  "missing": [
    { "concept": "SupplyChainDueDiligence", "expectedFrom": "A사", "blocking": true }
  ]
}
```

> **데모 포인트**: 여권 완성도 게이지가 86%로 뜨고, **"A사가 공급망 실사 정보를 아직 안 채웠습니다 — 이 상태로는 EU 출하 불가"** 라고 표시된다.
> 이것이 "한 회사가 여권을 못 채운다"는 프로젝트 명제를 **화면으로 증명**한다.

### 9.5 통합 질의 데모

```cypher
// 표준 개념 하나로, 출처가 다른 두 시스템의 데이터를 한 번에 조회
MATCH (c:Concept {id: "MoldTemperature"})<-[:ABOUT]-(cl:Claim)<-[:ASSERTS]-(b:Batch)
MATCH (st:SourceTerm)-[:MAPS_TO]->(c)
RETURN b.batchId, cl.value, cl.unit, st.raw AS 원시용어, st.system AS 출처
ORDER BY b.batchId
```

결과:
```
B-L1-004217 | 232.4 | Cel | L1_S24_F1578 | Bosch
B-L1-004218 | 231.8 | Cel | 사출온도       | KAMP
```

> **한 줄 질의로 Bosch와 KAMP가 함께 나온다.** 온톨로지 없이는 불가능한 화면이며, 이것이 온톨로지 파트의 시연 핵심이다.

---

## 10. 접근 권한 계층과 머클 트리 검증

### 10.1 문제

규제는 계층별로 다른 범위를 공개하라고 요구한다. 그런데:

> 일반 공중이 **탄소발자국 값 하나만** 받았을 때, 그 값이 진짜인지 어떻게 검증하나?
> 전체 문서를 줘야 해시를 대조할 수 있는데, 그러면 권한 계층이 무너진다.

### 10.2 해결 — 필드 단위 머클 트리

각 claim을 리프로 하는 머클 트리를 만들고, **루트만 온체인에 올린다.**

```
                    merkleRoot  ← 온체인
                   /          \
              H(01)            H(23)
             /     \          /     \
        leaf0    leaf1    leaf2    leaf3
      Carbon   MoldTemp  Defect   Viscosity
      (public) (operator)(auth)   (operator)
```

- `leaf_i = keccak256(canonical(claim_i))`
- 공개 대상에게는 **해당 리프 + 형제 해시 경로(proof)** 만 전달
- 검증자는 루트를 재계산해 온체인 값과 대조

### 10.3 검증 응답 예시

```json
{
  "productId": 912045,
  "claim": { "concept": "CarbonFootprint", "value": "12.4700", "unit": "KGM" },
  "proof": {
    "leafIndex": 0,
    "siblings": ["0x9a1f...", "0x33cd..."],
    "merkleRoot": "0x7a3f...",
    "onChain": { "blockNumber": 1284591, "txHash": "0x9d1c...",
                 "recordedAt": "2026-03-14T09:22:41Z", "submitter": "0xB0b..." }
  },
  "verified": true
}
```

> **일반 공중은 탄소발자국 하나만 보면서도, 그 값이 2026년 3월 14일에 기록된 원본과 동일함을 증명할 수 있다.**
> 나머지 99개 항목은 보지 못한다. 영업비밀은 지켜진다.

### 10.4 왜 ZKP를 쓰지 않는가

영지식증명이면 더 강한 프라이버시가 가능하지만 6주에 불가능하다. **머클 증명은 하루면 구현되고, 이 요구사항의 90%를 충족한다.** 질문받으면 "ZKP는 범위 밖으로 명시적 제외했고, 머클 증명으로 선택적 공개를 달성했다"고 답한다.

---

## 11. 스마트컨트랙트 설계

### 11.1 요구사항

| # | 요구사항 |
|---|---|
| R1 | 등록된 조각은 수정·삭제 불가 |
| R2 | 각 조직은 자기 단계만 등록 가능 |
| R3 | 부모 조각이 먼저 등록되어야 자식 등록 가능 |
| R4 | 누구나 검증 조회 가능 |
| R5 | 머클 증명 검증을 **온체인에서** 수행 |

### 11.2 `PassportLedger.sol`

```solidity
// SPDX-License-Identifier: MIT
pragma solidity ^0.8.24;

contract PassportLedger {
    enum Stage { Material, Molding, Assembly, Inspection }

    struct Fragment {
        bytes32 merkleRoot;
        bytes32 parentsHash;
        address submitter;
        uint64  recordedAt;
        uint16  claimCount;
        Stage   stage;
        bool    exists;
    }

    uint8 public constant MAX_PARENTS = 8;

    address public immutable admin;

    mapping(bytes32 => Fragment)  private _fragments;
    mapping(bytes32 => bytes32[]) private _parentsOf;
    mapping(address => bool)      public  isRegistrar;
    mapping(address => Stage)     public  stageOf;

    event FragmentRegistered(
        bytes32 indexed fragmentId,
        Stage   indexed stage,
        address indexed submitter,
        bytes32 merkleRoot,
        uint16  claimCount,
        uint64  recordedAt
    );

    error NotAdmin();
    error NotRegistrar();
    error WrongStage(Stage expected, Stage actual);
    error FragmentExists(bytes32 id);
    error UnknownParent(bytes32 id);
    error TooManyParents(uint256 given);
    error FragmentNotFound(bytes32 id);

    constructor() { admin = msg.sender; }

    modifier onlyAdmin() {
        if (msg.sender != admin) revert NotAdmin();
        _;
    }

    function grantRegistrar(address who, Stage s) external onlyAdmin {
        isRegistrar[who] = true;
        stageOf[who]     = s;
    }

    /// @notice 여권 조각 등록. 한 번 등록되면 영원히 수정 불가.
    function registerFragment(
        bytes32            fragmentId,
        Stage              stage,
        bytes32            merkleRoot,
        uint16             claimCount,
        bytes32[] calldata parents,
        bytes32            parentsHash
    ) external {
        if (!isRegistrar[msg.sender])     revert NotRegistrar();
        if (stageOf[msg.sender] != stage) revert WrongStage(stageOf[msg.sender], stage);
        if (_fragments[fragmentId].exists) revert FragmentExists(fragmentId);
        if (parents.length > MAX_PARENTS)  revert TooManyParents(parents.length);

        for (uint256 i = 0; i < parents.length; i++) {
            if (!_fragments[parents[i]].exists) revert UnknownParent(parents[i]);
            _parentsOf[fragmentId].push(parents[i]);
        }

        _fragments[fragmentId] = Fragment({
            merkleRoot:  merkleRoot,
            parentsHash: parentsHash,
            submitter:   msg.sender,
            recordedAt:  uint64(block.timestamp),
            claimCount:  claimCount,
            stage:       stage,
            exists:      true
        });

        emit FragmentRegistered(
            fragmentId, stage, msg.sender, merkleRoot, claimCount, uint64(block.timestamp)
        );
    }

    /// @notice 단일 claim의 머클 증명을 온체인에서 검증한다.
    function verifyClaim(
        bytes32            fragmentId,
        bytes32            leaf,
        uint256            leafIndex,
        bytes32[] calldata siblings
    ) external view returns (bool) {
        Fragment storage f = _fragments[fragmentId];
        if (!f.exists) revert FragmentNotFound(fragmentId);

        bytes32 node = leaf;
        uint256 idx  = leafIndex;
        for (uint256 i = 0; i < siblings.length; i++) {
            node = (idx & 1 == 0)
                ? keccak256(abi.encodePacked(node, siblings[i]))
                : keccak256(abi.encodePacked(siblings[i], node));
            idx >>= 1;
        }
        return node == f.merkleRoot;
    }

    function getFragment(bytes32 id) external view returns (Fragment memory) {
        Fragment storage f = _fragments[id];
        if (!f.exists) revert FragmentNotFound(id);
        return f;
    }

    function getParents(bytes32 id) external view returns (bytes32[] memory) {
        return _parentsOf[id];
    }
}
```

### 11.3 설계 결정 기록

| 결정 | 근거 |
|---|---|
| 수정 함수를 **만들지 않음** | R1. 없는 함수는 공격 표면도 아니다 |
| `dataHash` → **`merkleRoot`** | 선택적 공개(권한 계층) 요구사항 |
| `verifyClaim`을 **온체인 view 함수**로 | 검증 로직이 체인에 있어야 신뢰 가능. view라 가스 무료 |
| `parents` 배열 온체인 저장 | 사슬 무결성을 컨트랙트가 강제 |
| 부모 상한 8개 | 가스 상한 방어. 초과분은 `parentsHash`로 무결성 유지 |
| upgradeable 패턴 미사용 | 업그레이드 가능 = 수정 가능. 취지에 정면 배치 |

### 11.4 테스트 계획 (Hardhat)

| 테스트 | 기대 |
|---|---|
| 동일 fragmentId 재등록 | `FragmentExists` revert |
| 타 단계 조직이 등록 | `WrongStage` revert |
| 미등록 부모 참조 | `UnknownParent` revert |
| 부모 9개 전달 | `TooManyParents` revert |
| 정상 머클 증명 | `verifyClaim == true` |
| **claim 값 1바이트 변조** | `verifyClaim == false` ← **핵심** |
| 잘못된 형제 경로 | `verifyClaim == false` |
| 다른 fragment의 증명 재사용 | `verifyClaim == false` |
| 비권한 계정 grantRegistrar | `NotAdmin` revert |

---

## 12. 탄소발자국 누적 계산

여권의 핵심 항목이자 **빅데이터 파트의 실질적 근거**다.

### 12.1 계산 모델 (cradle-to-gate)

```
배치 탄소발자국 = 자체 공정 배출 + Σ(부모 배치 탄소 × 기여 비율)
```

**자체 공정 배출**:
```
공정배출(kgCO2e) = Σ_stations (체류시간_h × 설비전력_kW × 전력배출계수)
                 + 제품수 × 소재원단위
```

| 항목 | 출처 |
|---|---|
| 체류시간 | `train_date.csv` 스테이션 간 시각 차 (**실데이터**) |
| 설비 전력 | 공정 유형별 가정값 (**우리가 정의**) |
| 전력 배출계수 | 국가 전력 배출계수 공개값 (**공개 통계**) |
| 소재 원단위 | 소재별 공개 LCA 값 (**공개 통계**) |

### 12.2 부모 승계 질의

```cypher
MATCH (b:Batch {batchId:$id})-[r:DERIVED_FROM]->(p:Batch)
MATCH (p)-[:ASSERTS]->(c:Claim)-[:ABOUT]->(:Concept {id:"CumulativeCarbonFootprint"})
WITH b, sum(toFloat(c.value) * r.contribCount) / sum(r.contribCount) AS inherited
MATCH (b)-[:ASSERTS]->(own:Claim)-[:ABOUT]->(:Concept {id:"ProcessCarbonFootprint"})
RETURN inherited + toFloat(own.value) AS cumulative
```

> **계보 그래프가 두 가지 용도로 쓰인다** — 불량 역추적(위로)과 탄소 누적(위로 합산). 그래프 DB를 쓰는 이유가 두 배로 강해진다.

### 12.3 정직성 요구

발표와 화면에 **반드시 명시**한다:

> "체류시간은 실측 데이터이고, 설비 전력·배출계수는 공개 통계 기반 가정값입니다. 실제 도입 시 설비 계측값으로 대체됩니다."

숨기면 질문 한 번에 무너진다. 먼저 밝히면 오히려 신뢰를 얻는다.

---

## 13. 예측 모델

### 13.1 문제 정의

상류(A·B사) 공정 데이터로 **하류 불량 위험 배치를 사전 식별**한다. 산출값은 여권의 성능·품질 섹션에 기여한다.

### 13.2 평가 지표 — 정확도를 쓰지 않는다

Bosch 불량률은 약 0.6%다. 전부 정상이라 찍어도 정확도 99.4%가 나오므로 무의미하다.

| 지표 | 정의 | 목표 |
|---|---|---|
| **Top-1% Recall** | 위험도 상위 1%에서 실제 불량을 잡은 비율 | **≥ 15%** (최소) / 25% (목표) |
| **Lift @1%** | 무작위 대비 배수 | **≥ 15배** |
| MCC | 불균형 표준 지표 | 참고 |
| PR-AUC | — | 참고 |

현장 언어: *"전수검사가 불가능하니 상위 1%만 집중검사한다. 그 1%에 실제 불량의 몇 %가 들어있는가."*

### 13.3 파이프라인

| 단계 | 도구 | 비고 |
|---|---|---|
| 피처 생성 | **Spark** (14.3GB) | 분산 처리의 실질 근거 |
| 학습 | **LightGBM** (단일 노드) | Spark MLlib은 GBDT가 약하다. 전처리는 분산, 학습은 로컬 |
| 불균형 | `scale_pos_weight`, 계층 샘플링 | SMOTE는 이 규모에서 비효율 |
| 검증 | **시간 기반 분할** | 랜덤 분할은 시간 누수 발생 |
| 서빙 | 모델 파일 → Spark broadcast | 실시간 스코어링 |

### 13.4 실패 시 대비책

W5 종료까지 Top-1% Recall이 15% 미만이면:
1. 룰 기반 이상탐지(관리도 3σ)로 대체
2. 발표에서 지표를 숨기지 않고 데이터 난이도로 정직하게 설명

**예측은 시연에서 가장 먼저 버릴 수 있는 부분이다.** 프로젝트 성립 조건이 아니다.

---

## 14. API 명세

| 메서드 | 경로 | 설명 |
|---|---|---|
| `GET` | `/01/{gtin}/21/{serial}` | **GS1 Digital Link 리졸버** → 여권 뷰어 |
| `GET` | `/api/passport/{productId}` | 여권 조회 (권한 계층 필터링) |
| `GET` | `/api/passport/{productId}/completeness` | **여권 완성도 검증** |
| `POST` | `/api/passport/{productId}/verify` | **머클 증명 검증** |
| `GET` | `/api/fragments` | 조각 목록 (조직·기간·상태 필터) |
| `GET` | `/api/fragments/{fragmentId}` | 조각 상세 + 온체인 메타 |
| `GET` | `/api/ontology/concepts` | 표준 개념 목록 |
| `GET` | `/api/ontology/mappings` | **원시용어 → 개념 매핑 테이블** |
| `GET` | `/api/ontology/query?concept=` | **표준 개념으로 통합 조회** |
| `GET` | `/api/trace/upstream/{productId}` | 역추적 (원인 후보) |
| `GET` | `/api/trace/downstream/{fragmentId}` | 영향 범위 (리콜 대상) |
| `GET` | `/api/carbon/{productId}` | 탄소발자국 누적 내역 |
| `GET` | `/api/risk/top` | 위험 조각 Top-N |
| `GET` | `/api/stream/live` | SSE 실시간 이벤트 |
| `POST` | `/api/demo/tamper` | **데모용 변조 트리거** |

### 권한 헤더

```
X-Access-Tier: public | operator | authority
```

데모에서는 화면 토글로 전환한다. 실제 인증은 범위 밖.

### 여권 조회 응답 (public 계층)

```json
{
  "productId": 912045,
  "gs1Link": "https://dpp.passchain.dev/01/08801234567890/21/912045",
  "tier": "public",
  "sections": {
    "Identification": [
      { "concept": "Manufacturer", "value": "D사", "verified": true },
      { "concept": "ModelName",    "value": "BRK-2200", "verified": true }
    ],
    "Environment": [
      { "concept": "CumulativeCarbonFootprint", "value": "12.4700",
        "unit": "KGM", "verified": true,
        "proofAvailable": true, "contributedBy": ["A사","B사","C사","D사"] }
    ]
  },
  "hiddenCount": 71,
  "completeness": 0.86
}
```

> `hiddenCount: 71` — **"71개 항목은 권한이 없어 표시되지 않습니다"** 가 화면에 뜬다. 권한 계층이 작동함을 한눈에 보여준다.

---

## 15. 화면 명세

### 화면 1 — 여권 뷰어 (공개용) ★

QR 스캔의 도착지. **심사위원이 휴대폰으로 직접 볼 화면.**

| 영역 | 내용 |
|---|---|
| 헤더 | 제품 이미지, 모델명, 제조사, GTIN |
| **완성도 게이지** | 86% + 섹션별 막대 |
| 탄소발자국 | **누적 값 크게** + 단계별 기여 막대 (A사 4.2 / B사 3.1 / …) |
| 섹션 아코디언 | 식별 / 소재 / 환경 / 성능 / 공급망 / 폐기 |
| 각 항목 | 값 + **✅ 검증됨 배지** (클릭 시 머클 증명 상세) |
| 하단 | 🔒 "71개 항목은 권한 필요" |
| 권한 토글 | public ↔ operator ↔ authority (데모용) |

### 화면 2 — 온톨로지 매핑 뷰 ★

**이 프로젝트가 온톨로지 프로젝트임을 증명하는 화면.**

| 영역 | 내용 |
|---|---|
| 좌측 | 원시 용어 목록 (출처 배지: Bosch / KAMP) |
| 중앙 | **매핑 선** (원시 → 표준 개념), 단위 변환 표시 |
| 우측 | 표준 개념 트리 (여권 섹션별 그룹) |
| 하단 | 표준 개념 클릭 시 **출처가 다른 데이터가 한 표에** |
| 상태 | 미매핑 용어 개수 경고 |

### 화면 3 — 조각 상세 + 위변조 검증 ★

| 영역 | 내용 |
|---|---|
| 좌측 | 조각 원본 JSON + claim 목록 |
| 우측 | 온체인 기록 (머클 루트, 블록, 시각, 제출자) |
| 중앙 | **[검증] 버튼** — claim 단위 개별 검증 가능 |
| 결과 | ✅ / ❌ + 머클 경로 시각화 + 변경 필드 diff |

**시각 설계**: 검증 실패 시 해당 리프에서 루트까지 경로가 붉게 타오르며 화면 톤이 전환된다.

### 화면 4 — 역추적 · 리콜 · 위험 ★

| 영역 | 내용 |
|---|---|
| 상단 | **리콜 범위 비교** — 전체 N개 vs 정밀 M개, 축소율 % (가장 크게) |
| 중앙 | 계보 그래프 (역추적 ↑ / 영향범위 ↓ 토글) |
| 우측 | 원인 후보 순위표 |
| 하단 | 위험 조각 Top-10 |

### 화면 5 — 운영 대시보드 (선택)

실시간 스트림, 조직별 처리량, 앵커링 로그. **일정이 밀리면 가장 먼저 버린다.**

---

## 16. 기술 스택

| 영역 | 선택 | 이유 |
|---|---|---|
| 컨트랙트 | Solidity 0.8.24 + Hardhat | 자료·툴링 압도적. Fabric은 환경 구축만 2주 |
| 체인 | Hardhat 로컬 → Polygon Amoy | 개발은 로컬, 데모는 실제 테스트넷 |
| 체인 연동 | **web3.py** | 백엔드를 Python으로 통일 |
| 스트리밍 | Kafka (KRaft) | Zookeeper 제거로 컨테이너 절약 |
| 처리 | PySpark Structured Streaming | 14.3GB 근거 |
| RDB | PostgreSQL 16 | JSONB로 조각 원본 저장 |
| 그래프 | **Neo4j 5** | 온톨로지 + 계보. 팀 경험 있음 |
| 백엔드 | FastAPI | Spark·ML과 언어 통일 |
| 프론트 | React + Vite + TypeScript | — |
| 그래프 시각화 | Cytoscape.js | DAG 레이아웃 |
| QR | `qrcode`(py) / `qrcode.react` | GS1 Digital Link 인코딩 |
| ML | LightGBM | 불균형 대용량 테이블 표준 |
| 인프라 | Docker Compose | — |

### 메모리 견적 (W1 필수 검증)

| 서비스 | 예상 |
|---|---|
| Kafka (KRaft) | 1.0 GB |
| Spark | 2.0 GB |
| Neo4j | 1.5 GB |
| PostgreSQL | 0.5 GB |
| Hardhat 노드 | 0.3 GB |
| FastAPI | 0.5 GB |
| 프론트 (dev) | 0.5 GB |
| **합계** | **약 6.3 GB** |

> **8GB는 빠듯하고 16GB를 권장한다.** W1 첫 이틀에 실측하고, 미달이면 Spark를 경량 설정으로 낮추거나 학습을 팀원 로컬 PC로 분리한다.

---

## 17. 6주 일정과 역할 분담

### 역할 (5인)

| 역할 | 담당 |
|---|---|
| **D — 데이터/파이프라인** | Replayer, Kafka, Spark 스트리밍, 배치 형성, 탄소 계산 |
| **O — 온톨로지/그래프** ⭐ | 개념 체계, 매핑 테이블, Neo4j 모델, 완성도 검증, 계보 질의 |
| **B — 블록체인/백엔드** | 컨트랙트, 머클 트리, Anchor Worker, 검증 API |
| **M — ML** | 피처 엔지니어링, 모델 학습·평가, 서빙 |
| **F — 프론트엔드** | 화면 4~5개, 그래프 시각화, QR |

> **이전 설계 대비 O의 비중이 크게 올랐다.** 온톨로지가 중심축이므로 가장 경험 있는 인원을 배치한다.
> **B는 W3부터 여유가 생긴다.** 컨트랙트+머클은 1.5주면 끝난다. W4부터 백엔드 API 전반과 F 지원으로 재배치한다.

### 주차별 계획

| 주차 | 목표 | 산출물 | 게이트 |
|---|---|---|---|
| **W1** | **리스크 검증** | Docker Compose 기동, Bosch 다운로드·EDA, 배치 재매핑 실증, 메모리 실측, KAMP 확보 | **재매핑 성립 / 서버가 버티는가** — 막히면 주제 조정 |
| **W2** | 파이프라인 + 온톨로지 골격 | Replayer→Kafka→Spark→Postgres 관통, 개념 체계 v1(30개), 매핑 테이블 v1 | 스트림 end-to-end 1건 관통 |
| **W3** | 머클 앵커링 + 매핑 완성 | 머클 트리, `PassportLedger.sol` + 테스트 전항목, **KAMP 접붙이기**, Neo4j 적재 | **claim 1바이트 변조 탐지 성공** |
| **W4** | 여권 조립 + 화면 | 조각 병합, 권한 계층, 완성도 검증, 화면 1·3 | **QR → 여권 → 검증 관통** |
| **W5** | 추적 + 탄소 + 예측 | 역추적·영향범위, 탄소 누적, 화면 2·4, 모델 학습 | Top-1% Recall 측정치 확보 |
| **W6** | 통합·안정화 | 버그 수정, 리허설 3회, **전체 시연 녹화**, 발표자료 | 리허설 3회 연속 성공 |

### 마일스톤 우선순위 (밀릴 때 버리는 순서)

```
버리는 순서 →  ① 화면5 운영 대시보드   ② 예측 모델   ③ 탄소발자국
절대 사수  →  QR→여권 조회 · 온톨로지 통합 조회 · 머클 위변조 검증 · 역추적/리콜
```

---

## 18. 검증 가능한 성공 기준

| # | 기준 | 측정 방법 | 임계값 |
|---|---|---|---|
| S1 | **claim 변조 탐지** | 임의 claim 1바이트 변조 후 `verifyClaim` | **100% 탐지** (자동 100회) |
| S2 | **선택적 공개 검증** | public 계층 claim 1개 + 증명만으로 검증 | **성공**, 나머지 미노출 |
| S3 | 해시 재현성 | 서로 다른 프로세스에서 canonical 해시 | **100% 일치** |
| S4 | 사슬 무결성 | 부모 미등록 상태로 자식 등록 | **100% revert** |
| S5 | **온톨로지 통합 조회** | 표준 개념 1개로 질의 | **Bosch·KAMP 양쪽 결과 반환** |
| S6 | **여권 완성도 검증** | 필수 항목 누락 조작 | **누락 항목·책임 조직 정확 지목** |
| S7 | 역추적 응답 | 완제품 → 원인 후보 | **2초 이내**, 5홉 이내 |
| S8 | 리콜 범위 축소 | 정밀 리콜 / 전체 완제품 | **10% 이하** |
| S9 | 파이프라인 처리량 | Kafka→Spark→Postgres | **500 events/sec 이상** |
| S10 | 앵커링 지연 | 조각 생성 → 온체인 확정 | **30초 이내** |
| S11 | QR 도달 | 실제 휴대폰으로 스캔 | **3초 이내 여권 표시** |
| S12 | 예측 성능 | Top-1% Recall (홀드아웃) | **15% 이상** |
| S13 | 데모 안정성 | 전체 리허설 | **3회 연속 무중단** |

**S1·S2·S5·S6·S8이 핵심이다.** 나머지가 미달이어도 프로젝트는 성립하지만 이 다섯이 깨지면 성립하지 않는다.

---

## 19. 리스크와 대응

| # | 리스크 | 확률 | 영향 | 대응 |
|---|---|---|---|---|
| R1 | **서버 메모리 부족** | 높음 | 높음 | W1 실측. 미달 시 Spark 경량화, 학습은 로컬 분리 |
| R2 | **통합 비용 과소평가** | 높음 | 높음 | W2부터 매주 end-to-end 관통 유지. "각자 만들고 마지막에 합치기" 금지 |
| R3 | 배치 재매핑이 깨끗하지 않음 | 중간 | 높음 | W1 검증. 윈도우 크기 조정. 최악 시 계보를 제품 단위로 단순화 |
| R4 | **머클 인덱스 불일치 버그** | 중간 | 높음 | `leaf_index`를 concept 사전순으로 **고정**. 생성·검증이 동일 정렬 함수 사용. W3 교차 프로세스 테스트 |
| R5 | canonical 해시 불일치 | 중간 | 높음 | 구현을 단일 모듈로 강제. 수치는 전부 고정소수점 문자열 |
| R6 | **KAMP 데이터가 접붙이기 어려움** | 중간 | **높음** | W1에 스키마 확인. 안 맞으면 KAMP 컬럼명만 차용해 가상 소스 구성 (사실 명시) |
| R7 | 예측 성능 미달 | 중간 | 낮음 | Top-K 지표 사용. 미달 시 룰 기반 대체 |
| R8 | Bosch 14.3GB 처리 부담 | 중간 | 중간 | Kaggle API 다운로드. 개발 중 10% 샘플, 최종 측정만 전량 |
| R9 | **데모 당일 실패** | 중간 | 높음 | **전체 시연 녹화본 필수**. 라이브 흔들리면 즉시 전환 |
| R10 | 블록체인 담당 유휴 | 높음 | 중간 | W4부터 백엔드로 재배치 (일정 반영 완료) |
| R11 | 테스트넷 불안정 | 낮음 | 중간 | 로컬 Hardhat 병행 유지 |
| R12 | **규제 해석 오류** | 낮음 | 중간 | "규제를 준수한다"가 아니라 **"규제 요구사항을 참조해 설계했다"** 로 표현. 법적 준수 주장 금지 |

---

## 20. 데모 시나리오 (4분)

### Act 0 — 훅 (25초, 슬라이드)

> "**2027년 2월 18일부터, EU에 배터리를 팔려면 디지털 여권이 없으면 못 팝니다.** 6개월 남았습니다.
> 그다음은 섬유, 가구, 전자제품, 타이어 순입니다.
>
> 여권에는 약 100개 항목이 들어갑니다. 소재 원산지, 탄소발자국, 공정 이력, 재활용 비율.
> **문제는 이걸 한 회사가 채울 수 없다는 겁니다.**
> 소재사·가공사·조립사·완성차가 나눠 채워야 하는데, 회사마다 데이터 형식이 다르고, 서로가 채운 값을 믿지 못합니다."

### Act 1 — QR로 여권 열기 (45초, 화면 1) ★

- **심사위원에게 QR을 보여주고 직접 찍게 한다**
- 휴대폰에 여권이 뜸: 모델명, 제조사, **탄소발자국 12.47 kgCO2e**
- 탄소 기여 막대: A사 4.2 / B사 3.1 / C사 2.9 / D사 2.3 → *"4개 회사가 나눠 채운 값입니다"*
- 완성도 게이지 **86%**, 하단에 🔒 **"71개 항목은 권한이 필요합니다"**
- 권한 토글 → `authority` 전환 → 항목이 펼쳐짐
- 멘트: *"규제가 요구하는 3단계 권한을 그대로 구현했습니다."*

### Act 2 — 온톨로지 (50초, 화면 2) ★

- *"이 여권은 어떻게 채워졌을까요? 회사마다 부르는 이름이 다릅니다."*
- 좌측: `L1_S24_F1578` (Bosch) / `사출온도` (KAMP) / `금형온도_1` (KAMP)
- 매핑 선이 하나의 표준 개념 `MoldTemperature`로 수렴 (`사출온도(℉)`는 단위 변환 표시)
- **표준 개념 클릭 → 출처가 다른 데이터가 한 표에 나온다**
- 멘트: *"백엔드는 원시 컬럼명을 전혀 모릅니다. 표준 개념으로만 질의합니다. 새 협력사가 들어와도 매핑만 추가하면 됩니다."*
- 완성도 경고: **"A사가 공급망 실사 정보를 안 채웠습니다 — 이 상태로는 EU 출하 불가"**

### Act 3 — 위변조 적발 (60초, 화면 3) ★★

- B사 조각 상세: 성형온도 **232.4℃**, ✅ 검증됨
- *"6개월 뒤 불량이 터졌고, B사가 로그를 고친다고 해봅시다."*
- **터미널로 DB를 직접 수정** (`232.4 → 228.0`)
- [검증] 클릭

```
❌ 위변조 감지
머클 루트(온체인)  0x7a3f…b21c   블록 #1,284,591 / 2026-03-14 09:22
재계산 루트        0x91e2…4d0a
불일치 claim       MoldTemperature   232.4000 → 228.0000
```

- 머클 경로가 리프에서 루트까지 붉게 타오름
- 멘트: *"앱에서 막은 게 아닙니다. **DB 관리자여도 못 속입니다.**"*
- 이어서: *"그리고 아까 일반 공중이 본 탄소발자국 값 하나도, 나머지 99개를 안 보고도 진위 검증이 됩니다."* → 머클 증명 시연

### Act 4 — 역추적과 리콜 (60초, 화면 4) ★★

- 불량 완제품 `#912045` → [원인 역추적]

```
D-L3-009012  ←  C-L2-000077  ←  B-L1-004217  ←  A-L0-002104 🔴
  (D사)          (C사)            (B사)          (A사 소재로트)
   정상           정상             정상           점도 이상치
```

- 결론: **A사 소재로트 `A-L0-002104`. 파생 배치의 불량률이 평균의 8배**
- [영향 범위 조회] → 하류로 그래프 확산

| 구분 | 개수 |
|---|---|
| 전체 리콜 (기존) | 1,240 |
| **정밀 리콜** | **37** |
| **축소율** | **97%** |

- 마무리: *"여권이 있으면 리콜 범위가 이렇게 줄어듭니다. 규제 대응이 비용이 아니라 자산이 되는 지점입니다."*

### 기술 증명 대응표

| 장면 | 증명 대상 | 비중 |
|---|---|---|
| Act 1 | GS1 표준 식별자, 권한 계층, 탄소 집계 | 백엔드·규제 정합 |
| **Act 2** | **온톨로지·지식그래프** | **핵심** |
| **Act 3** | **블록체인 + 머클 선택적 공개** | **핵심** |
| Act 4 | 그래프 탐색, 실질 가치 | 핵심 |
| (배경) | Kafka·Spark 14.3GB | Act 1·2에 녹여 설명 |

---

## 21. 범위 밖 (YAGNI)

의도적으로 **하지 않는다.** 질문받으면 "명시적으로 제외했다"고 답한다.

| 제외 항목 | 이유 |
|---|---|
| 토큰·코인 이코노미 | 본질과 무관. 주제를 흐린다 |
| **영지식증명(ZKP)** | 6주에 불가능. 머클 증명으로 선택적 공개 요구사항의 90% 충족 |
| 실제 GS1 GTIN 발급 | 유료·기업 등록 필요. 데모용 번호 사용 (명시) |
| DID/VC 완전 구현 | `did:example:` 형식만 차용 |
| 연합학습 | 별도 프로젝트 규모 |
| 컨트랙트 업그레이드 패턴 | **수정 가능성 = 프로젝트 취지 부정** |
| MetaMask 사용자 로그인 | 조직 지갑은 백엔드 관리 |
| 법적 준수 인증 | **"규제를 참조해 설계"까지만.** 준수 주장 금지 |
| 모바일 앱 | QR은 모바일 웹으로 충분 |
| 다국어 | 한국어 + 영어 라벨만 |

---

## 부록 A — W1 착수 체크리스트

- [ ] Kaggle 계정, Bosch 데이터 다운로드 (14.3GB, 시간 소요)
- [ ] KAMP 회원가입, 사출성형 데이터셋 확보 **및 컬럼 스키마 확인** (R6)
- [ ] 서버 사양 확인 및 메모리 실측
- [ ] Docker Compose 골격 (Kafka·Postgres·Neo4j·Hardhat) 기동
- [ ] `train_date.csv` 분석 → 배치 윈도우 크기 결정
- [ ] 배치 재매핑 프로토타입 → **부모 개수 분포 확인 (8개 상한 타당성)**
- [ ] 표준 개념 초안 30개 선정 (여권 섹션별 배분)
- [ ] Bosch 컬럼 중 매핑 대상 후보 선정
- [ ] 팀 역할 확정, W4 이후 B 재배치 합의

## 부록 B — 미결정 사항

| 항목 | 결정 시점 |
|---|---|
| 배치 윈도우 크기 (제품 50~200개) | W1 실측 후 |
| 온체인 부모 상한 8개의 타당성 | W1 재매핑 검증 후 |
| 표준 개념 최종 개수 (30~50) | W2 |
| 탄소 배출 원단위 출처 확정 | W3 |
| Polygon Amoy 사용 여부 | W4 |
| 프로젝트 정식 명칭 | W2 |

## 부록 C — 이전 설계(품질 이력 원장) 대비 변경점

| 구분 | 이전 | 이번 |
|---|---|---|
| 중심축 | 블록체인 위변조 방지 | **규제 대응 (DPP)** |
| 온톨로지 비중 | 곁들임 (10%) | **중심 (35%)** |
| 블록체인 비중 | 중심 (30%) | **신뢰 모듈 (10%)** |
| 앵커링 단위 | 문서 전체 해시 | **필드 단위 머클 루트** |
| 신규 요소 | — | 권한 계층, 선택적 공개, GS1 QR, 여권 완성도 검증, 탄소 누적 |
| KAMP | 선택 | **필수** (온톨로지 시연의 근거) |
| 계승 | Bosch 재매핑, 배치 계보, Kafka·Spark, 역추적·리콜, 6주 구조 | 그대로 |
