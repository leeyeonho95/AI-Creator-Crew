# 공급망 품질 이력 원장 — 설계 문서

> **프로젝트명(가칭)**: TraceChain
> **작성일**: 2026-08-13
> **문서 상태**: 설계 확정 대기 (팀 리뷰 필요)
> **기간**: 6주 / SSAFY 특화·공통 프로젝트

---

## 목차

1. [한 줄 정의와 문제 정의](#1-한-줄-정의와-문제-정의)
2. [왜 블록체인인가 (심사 방어 논리)](#2-왜-블록체인인가-심사-방어-논리)
3. [데이터 전략](#3-데이터-전략)
4. [시스템 아키텍처](#4-시스템-아키텍처)
5. [데이터 모델](#5-데이터-모델)
6. [스마트컨트랙트 설계](#6-스마트컨트랙트-설계)
7. [컴포넌트별 상세 설계](#7-컴포넌트별-상세-설계)
8. [API 명세](#8-api-명세)
9. [화면 명세](#9-화면-명세)
10. [예측 모델 설계](#10-예측-모델-설계)
11. [온톨로지 설계](#11-온톨로지-설계)
12. [기술 스택 확정](#12-기술-스택-확정)
13. [6주 일정과 역할 분담](#13-6주-일정과-역할-분담)
14. [검증 가능한 성공 기준](#14-검증-가능한-성공-기준)
15. [리스크와 대응](#15-리스크와-대응)
16. [데모 시나리오](#16-데모-시나리오)
17. [범위 밖 (YAGNI)](#17-범위-밖-yagni)

---

## 1. 한 줄 정의와 문제 정의

### 한 줄 정의

> 공급망에 속한 4개 회사가 각자의 공정 데이터를 **위조 불가능하게 기록**하고, 완제품 불량이 발생하면 **원인 단계를 역추적**하며, **리콜 대상 범위를 자동 산출**하는 웹 서비스.

### 해결하는 문제

제조 공급망에서 완제품 불량이 발생하면 원인 규명에 수개월이 걸리고, 그동안 리콜 범위를 좁히지 못해 정상 제품까지 전량 회수한다.

핵심은 **데이터가 없어서가 아니라, 각 사가 가진 데이터를 서로 믿지 못해서**다. 협력사가 제출한 공정 로그가 사고 이후에 수정된 것인지 검증할 방법이 없다. 실제로 국내에서 시험성적서 위조 사건이 반복적으로 발생했고, 책임 소재 분쟁은 소송으로 수년간 이어진다.

### 제공하는 가치

| 항목 | Before | After |
|---|---|---|
| 원인 규명 | 수개월, 분쟁 | 수 초, 데이터로 확정 |
| 리콜 범위 | 전량 (예: 1,240개) | 정밀 (예: 37개) |
| 데이터 신뢰 | 상호 불신 | 암호학적 증명 |
| 불량 대응 | 사후 | 사전 경보 |

---

## 2. 왜 블록체인인가 (심사 방어 논리)

### 핵심 명제

> **서로 못 믿는 여러 회사가 하나의 기록을 공유해야 하는데, 그 기록을 관리할 중립적 제3자가 없기 때문.**

### "DB로 하면 되지 않나"에 대한 단계별 반박

| 단계 | 반박 | 우리 답변 |
|---|---|---|
| 1 | DB에 로그를 쌓으면 된다 | DBA가 `UPDATE` 한 줄이면 과거가 바뀐다 |
| 2 | 감사 로그를 붙이면 된다 | 감사 로그도 같은 DB 안에 있다. 관리자 권한이면 함께 삭제된다 |
| 3 | append-only / WORM 스토리지 | 기술적으로는 개선. 그러나 **"그 스토리지는 누가 운영하나"** 로 질문이 이동할 뿐 |
| 4 | 각 사가 전자서명하면 된다 | 아래 표 참고 — 서명은 **삭제·은폐를 못 막는다** |
| 5 | 중립 공증기관을 두면 된다 | 그것이 비용이고, 그 기관도 신뢰해야 한다. **블록체인은 그 제3자를 코드로 대체하는 것** |

### 서명 vs 블록체인

| 위협 | 전자서명 | 블록체인 |
|---|---|---|
| 내용 위조 | 방어 | 방어 |
| **기록 삭제·은폐** | **방어 불가** | 방어 |
| 기록 시점 증명 | 불가 | 가능 |
| 순서·누락 증명 | 불가 | 가능 |

> 서명은 "누가 썼는지"를 증명하고, 블록체인은 "언제 썼고 그 뒤로 지운 적 없는지"를 증명한다.
> 현실의 은폐는 내용 수정이 아니라 **불리한 기록을 통째로 제출하지 않는** 형태로 일어난다.

### 보장 범위 (정직한 경계)

| 보장한다 | 보장하지 않는다 |
|---|---|
| 기록 후 변경 불가 | 입력값 자체의 진실성 |
| 기록 시점 증명 | 원본 데이터 보관 (오프체인 책임) |
| 기록 삭제 불가 | 프라이버시 (별도 설계) |
| 계보 사슬의 연속성 | 물리 세계와 데이터의 일치 |

**"입력이 거짓이면?"** 에 대한 공식 답변:
> 막지 못한다. 다만 현실의 위조는 대부분 "사고 발생 후 과거를 수정하는" 형태이며, 블록체인은 이를 완전히 차단한다. 사고를 예견하지 못한 시점에 미리 거짓을 심는 것은 훨씬 어렵다. 보조 방어로 통계적 이상 배치를 탐지한다.

### 알려진 약점 (선제적으로 인정할 것)

1. **참여 유인** — 서로 못 믿는 회사가 자발적으로 같은 시스템에 들어오지는 않는다. 현실에서는 원청의 구매력 또는 규제(EU 디지털제품여권 등)가 도입을 강제한다. 본 프로젝트는 원청 주도 모델을 가정한다.
2. **허가형 체인의 담합 가능성** — 노드 운영 주체가 소수면 이론상 담합이 가능하다. 목표는 완전한 무신뢰가 아니라 **신뢰 비용의 극적 인하**다.

### 발표용 결론 문장

> "블록체인이 만능이라고 주장하지 않습니다. **다자간 · 사후분쟁 · 규제요구** 세 조건이 겹칠 때만 맞고, 제조 공급망 품질 이력이 정확히 그 교집합입니다. 조건 하나라도 빠지면 저희도 DB를 씁니다."

---

## 3. 데이터 전략

### 전제: 공개된 다단계 공급망 데이터는 존재하지 않는다

회사들이 서로 공정 데이터를 공유하지 않는 것이 이 프로젝트가 푸는 문제 자체다. 따라서 전략은 "찾아온다"가 아니라 **"실제 데이터의 경계선을 재정의한다"** 이다.

### 3.1 메인 데이터셋 — Bosch Production Line Performance

| 항목 | 스펙 |
|---|---|
| 출처 | Kaggle (2016), 실제 Bosch 생산라인 |
| 규모 | 14.3GB, 제품 1,184,687개 |
| 구조 | 생산라인 4개(L0~L3) × 스테이션 51개 |
| 컬럼 규칙 | `L0_S0_F0` = Line 0, Station 0, Feature 0 |
| 라인별 피처 | L0:168, L1:513, L2:42, L3:245 |
| 파일 | `train_numeric.csv`(968 피처), `train_date.csv`(스테이션 통과 타임스탬프), `train_categorical.csv` |
| 라벨 | `Response` (0/1, 불량률 약 0.6%) |
| 결측 | 제품이 통과하지 않은 스테이션은 NaN → **제품마다 공정 경로가 다름** |

**선정 이유**: "제품이 여러 단계를 순차 통과하고, 각 단계에서 측정값이 기록되며, 최종 불량 여부가 나온다"는 계보(lineage) 구조가 **데이터에 이미 내장되어 있다.** 타임스탬프까지 있다. 14.3GB라는 크기 자체가 분산 처리의 정당성을 증명한다.

### 3.2 조직 경계 재매핑

| Bosch 라인 | 매핑 조직 | 역할 | 피처 수 |
|---|---|---|---|
| L0 | **A사** | 원료·전처리 | 168 |
| L1 | **B사** | 성형·가공 | 513 |
| L2 | **C사** | 조립 | 42 |
| L3 | **D사** | 최종검사 | 245 |

발표 시 표현:
> "실제 Bosch 생산라인 데이터입니다. 4개 라인을 독립 조직으로 가정해 조직 간 신뢰 문제를 재현했습니다."

### 3.3 배치 생성 규칙

Bosch는 제품(`Id`) 단위이며 배치 개념이 없다. 우리가 정의한다.

```
배치 = (라인, 시간 윈도우) 로 묶인 제품 집합
```

- 기준 시각: `train_date.csv`에서 해당 라인 **최초 스테이션 진입 시각**
- 윈도우 크기: 배치당 제품 **50~200개**가 되도록 조정 (W1에서 실측 후 확정)
- 배치 ID 규칙: `{조직}-{라인}-{윈도우인덱스}` 예) `B-L1-004217`
- 배치 불량률 = 배치 내 `Response=1` 비율

> **주의**: Bosch의 date 값은 실제 시각이 아니라 정규화된 상대 수치다. 데모 표시용 절대 시각으로 변환하는 매핑 함수를 별도로 둔다 (기준일 2026-01-01 + 상대값 × 스케일).

### 3.4 계보(부모-자식) 링크 생성

제품 `Id` 하나는 L0→L1→L2→L3 배치를 각각 하나씩 통과한다. 배치 단위 부모는 다대다가 된다.

```
B-L1-004217 의 부모
  = { 이 배치에 속한 제품들이 L0에서 소속됐던 배치들의 집합 }
```

시간 윈도우로 묶으므로 실제로는 직전 라인의 **인접 배치 2~5개**로 수렴할 것으로 예상한다 (W1 검증 항목).

- 온체인 저장 부모 수 상한: **8개** (기여 제품 수 기준 상위 8개)
- 8개 초과 시에도 `parentsHash`(전체 부모 목록의 해시)로 전체 무결성은 보장

### 3.5 보조 데이터셋 — KAMP 사출성형

| 항목 | 내용 |
|---|---|
| 출처 | [KAMP](https://www.kamp-ai.kr/) (중기부 운영, 회원가입 후 무료) |
| 용도 | **B사 라인의 일부를 KAMP 데이터로 대체** |
| 목적 | 온톨로지 데모의 진정성 확보 |

**왜 필요한가**: Bosch 컬럼은 익명화되어 있어 `L1_S24_F1578`이 물리적으로 무엇인지 알 수 없다. 이 상태로는 "서로 다른 용어를 정렬한다"는 온톨로지 데모가 공허해진다. KAMP 사출성형 데이터는 컬럼명이 한글로 명확하므로, B사 데이터 소스를 KAMP로 접붙이면 **실제로 출처가 다르고 스키마가 다른 두 데이터를 통합**하는 시연이 가능해진다.

### 3.6 프로토타입용 — UCI SECOM

1,567행 × 590 피처. 가볍다. **W1~W2에 파이프라인을 뚫는 용도로만** 사용하고 최종 산출물에서는 빠진다.

### 3.7 우리가 만들어내는 것 (숨기지 않고 명시)

| 실제 데이터 | 우리가 정의하는 것 |
|---|---|
| 센서 측정값, 공정 경로, 타임스탬프, 불량 라벨 | 조직 경계 (라인 → 회사) |
| 스테이션 간 순차 흐름 | 배치 묶음 규칙 |
| 실제 불량률 분포 | 위변조 시나리오 (데모용, 라이브 생성) |

---

## 4. 시스템 아키텍처

```
┌─────────────────────────────────────────────────────────────┐
│  데이터 소스                                                  │
│  Bosch CSV (14.3GB)          KAMP 사출성형 CSV               │
└───────────────┬─────────────────────────┬───────────────────┘
                │                         │
                ▼                         ▼
        ┌───────────────────────────────────────┐
        │  Replayer (Python)                    │
        │  타임스탬프 순 정렬 → 배속 재생        │
        └───────────────┬───────────────────────┘
                        │
                        ▼
        ┌───────────────────────────────────────┐
        │  Kafka                                │
        │  토픽: line.a / line.b / line.c / line.d │
        └───────────────┬───────────────────────┘
                        │
                        ▼
        ┌───────────────────────────────────────┐
        │  Spark Structured Streaming           │
        │  · 윈도우 집계 → 배치 형성             │
        │  · 품질 지표 산출                      │
        │  · 위험도 예측 (모델 적용)              │
        │  · 품질 증명서(JSON) 생성              │
        └───┬─────────────┬─────────────┬───────┘
            │             │             │
            ▼             ▼             ▼
    ┌───────────┐  ┌───────────┐  ┌──────────────┐
    │PostgreSQL │  │  Neo4j    │  │ Anchor Queue │
    │증명서 원본 │  │계보 그래프 │  │              │
    │+ 메타데이터│  │+ 온톨로지  │  └──────┬───────┘
    └─────┬─────┘  └─────┬─────┘         │
          │              │               ▼
          │              │      ┌──────────────────┐
          │              │      │ Anchor Worker    │
          │              │      │ canonical JSON   │
          │              │      │ → keccak256      │
          │              │      │ → registerBatch()│
          │              │      └────────┬─────────┘
          │              │               ▼
          │              │      ┌──────────────────┐
          │              │      │ BatchLedger.sol  │
          │              │      │ (Polygon Amoy)   │
          │              │      └────────┬─────────┘
          │              │               │
          └──────────────┴───────────────┘
                         │
                         ▼
              ┌────────────────────┐
              │ FastAPI 백엔드      │
              │ 조회·검증·역추적     │
              └─────────┬──────────┘
                        ▼
              ┌────────────────────┐
              │ React 대시보드      │
              │ 화면 4개            │
              └────────────────────┘
```

### 핵심 설계 원칙 3가지

**원칙 1 — 온체인에는 지문만 올린다**
원본 데이터는 각 조직의 오프체인 저장소(PostgreSQL)에 남고, 온체인에는 해시·계보·메타만 기록한다. 용량·비용·영업비밀 세 문제를 동시에 해결한다.

**원칙 2 — 탐색은 그래프, 검증은 체인**
역추적 질의는 Neo4j가 수행하고, 그 결과가 조작되지 않았음은 온체인 해시로 검증한다. 온체인에서 그래프 순회를 하지 않는다 (가스·성능상 비현실적). 역할을 분리하는 것이 정직하고 실무적이다.

**원칙 3 — 앵커링은 배치 단위, 비동기**
제품 단위(118만 건) 앵커링은 불가능하다. 배치 단위(라인당 ~1만 건)로 묶고, 큐를 통해 비동기 전송하여 스트리밍 파이프라인이 체인 지연에 막히지 않게 한다.

---

## 5. 데이터 모델

### 5.1 품질 증명서 (Quality Certificate)

앵커링 대상이 되는 정규 문서. 이것의 해시가 온체인에 올라간다.

```json
{
  "schemaVersion": "1.0",
  "batchId": "B-L1-004217",
  "stage": 1,
  "producer": "B사",
  "productCount": 128,
  "window": {
    "startTick": "412.3400",
    "endTick": "412.8900"
  },
  "metrics": {
    "moldTemp_mean": "232.4000",
    "moldTemp_std": "3.1200",
    "pressure_mean": "88.7500",
    "cycleTime_mean": "14.2300"
  },
  "defectRate": "0.0078",
  "riskScore": "0.1200",
  "parents": ["A-L0-002104", "A-L0-002105"],
  "parentsHash": "0x4b1e...",
  "createdAt": "2026-03-14T09:22:41Z"
}
```

#### 해시 계산 규칙 (반드시 지킬 것)

해시가 재현되지 않으면 시스템 전체가 무너진다. 다음을 **강제한다**:

| 규칙 | 이유 |
|---|---|
| JSON 키를 **사전순 정렬** | 키 순서가 바뀌면 해시가 달라짐 |
| **모든 수치를 고정 소수점 문자열**로 저장 (`"232.4000"`) | 부동소수점 직렬화는 언어·버전마다 다름. 최대 함정 |
| 공백 없는 compact 직렬화 (`separators=(',',':')`) | 포맷 차이 제거 |
| UTF-8, 이스케이프 최소화 | 인코딩 차이 제거 |
| 해시 함수: **keccak256** | Solidity 기본과 일치 |

> 이 규칙은 `common/canonical.py` 한 곳에만 구현하고, 생성·검증 양쪽이 반드시 같은 함수를 호출한다. 중복 구현 금지.

### 5.2 PostgreSQL 스키마

```sql
CREATE TABLE batch (
    batch_id        VARCHAR(32) PRIMARY KEY,
    stage           SMALLINT      NOT NULL,
    producer        VARCHAR(16)   NOT NULL,
    product_count   INT           NOT NULL,
    window_start    NUMERIC(12,4) NOT NULL,
    window_end      NUMERIC(12,4) NOT NULL,
    defect_rate     NUMERIC(8,6)  NOT NULL,
    risk_score      NUMERIC(8,6),
    certificate     JSONB         NOT NULL,   -- 증명서 원본
    data_hash       CHAR(66)      NOT NULL,   -- 0x + 64
    parents_hash    CHAR(66)      NOT NULL,
    tx_hash         CHAR(66),                 -- 앵커링 후 채워짐
    block_number    BIGINT,
    anchored_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE batch_parent (
    batch_id        VARCHAR(32) REFERENCES batch(batch_id),
    parent_id       VARCHAR(32) REFERENCES batch(batch_id),
    contrib_count   INT NOT NULL,             -- 기여 제품 수
    on_chain        BOOLEAN NOT NULL,         -- 상위 8개 안에 들었는지
    PRIMARY KEY (batch_id, parent_id)
);

CREATE TABLE product (
    product_id      BIGINT PRIMARY KEY,       -- Bosch Id
    l0_batch        VARCHAR(32),
    l1_batch        VARCHAR(32),
    l2_batch        VARCHAR(32),
    l3_batch        VARCHAR(32),
    is_defect       BOOLEAN NOT NULL
);

CREATE INDEX idx_batch_stage    ON batch(stage);
CREATE INDEX idx_batch_risk     ON batch(risk_score DESC);
CREATE INDEX idx_product_l0     ON product(l0_batch);
```

### 5.3 Neo4j 그래프 모델

```
(:Organization {name, stage})
        │ :OPERATES
        ▼
(:Batch {batchId, stage, defectRate, riskScore, dataHash, txHash, anchoredAt})
        │ :DERIVED_FROM {contribCount}     ← 자식에서 부모로
        ▼
(:Batch)

(:Batch)-[:CONTAINS]->(:Product {productId, isDefect})

(:Batch)-[:MEASURED]->(:QualityMetric {canonicalTerm, value})
(:QualityMetric)-[:INSTANCE_OF]->(:Concept {uri, label})
(:SourceTerm {raw, source})-[:MAPS_TO]->(:Concept)
```

#### 핵심 질의 2개

**역추적 — 불량품에서 원인 배치까지**
```cypher
MATCH path = (p:Product {productId: $pid})<-[:CONTAINS]-(b:Batch)
             -[:DERIVED_FROM*1..5]->(ancestor:Batch)
RETURN ancestor.batchId,
       ancestor.stage,
       ancestor.defectRate,
       length(path) AS hops
ORDER BY ancestor.defectRate DESC
LIMIT 10
```

**영향 범위 — 원인 배치가 오염시킨 완제품 전부**
```cypher
MATCH (root:Batch {batchId: $rootId})<-[:DERIVED_FROM*1..5]-(desc:Batch)
WHERE desc.stage = 3
MATCH (desc)-[:CONTAINS]->(p:Product)
RETURN count(DISTINCT p) AS recallScope,
       collect(DISTINCT desc.batchId)[..50] AS affectedBatches
```

---

## 6. 스마트컨트랙트 설계

### 6.1 요구사항

| # | 요구사항 |
|---|---|
| R1 | 등록된 배치는 **수정·삭제 불가** |
| R2 | 각 조직은 **자기 단계만** 등록 가능 |
| R3 | 부모 배치가 **먼저 등록되어 있어야** 자식 등록 가능 (사슬 무결성) |
| R4 | 누구나 검증 조회 가능 (읽기 무권한) |
| R5 | 불량률 임계 초과 시 이벤트 발생 (하류 경보) |

### 6.2 `BatchLedger.sol`

```solidity
// SPDX-License-Identifier: MIT
pragma solidity ^0.8.24;

contract BatchLedger {
    enum Stage { RawMaterial, Molding, Assembly, FinalInspection }

    struct Batch {
        bytes32 dataHash;
        bytes32 parentsHash;
        address submitter;
        uint64  recordedAt;
        Stage   stage;
        bool    exists;
    }

    uint8  public constant MAX_PARENTS        = 8;
    uint16 public constant DEFECT_THRESHOLD_BP = 200;  // 2.00%

    address public immutable admin;

    mapping(bytes32 => Batch)     private _batches;
    mapping(bytes32 => bytes32[]) private _parentsOf;
    mapping(address => bool)      public  isRegistrar;
    mapping(address => Stage)     public  stageOf;

    event BatchRegistered(
        bytes32 indexed batchId,
        Stage   indexed stage,
        address indexed submitter,
        bytes32 dataHash,
        uint64  recordedAt
    );
    event QualityAlert(bytes32 indexed batchId, uint16 defectRateBp);

    error NotAdmin();
    error NotRegistrar();
    error WrongStage(Stage expected, Stage actual);
    error BatchAlreadyExists(bytes32 batchId);
    error UnknownParent(bytes32 parentId);
    error TooManyParents(uint256 given);
    error BatchNotFound(bytes32 batchId);

    constructor() { admin = msg.sender; }

    modifier onlyAdmin() {
        if (msg.sender != admin) revert NotAdmin();
        _;
    }

    function grantRegistrar(address who, Stage s) external onlyAdmin {
        isRegistrar[who] = true;
        stageOf[who]     = s;
    }

    /// @notice 배치 등록. 한 번 등록되면 영원히 수정 불가.
    function registerBatch(
        bytes32            batchId,
        Stage              stage,
        bytes32            dataHash,
        bytes32[] calldata parents,
        bytes32            parentsHash,
        uint16             defectRateBp
    ) external {
        if (!isRegistrar[msg.sender])       revert NotRegistrar();
        if (stageOf[msg.sender] != stage)   revert WrongStage(stageOf[msg.sender], stage);
        if (_batches[batchId].exists)       revert BatchAlreadyExists(batchId);
        if (parents.length > MAX_PARENTS)   revert TooManyParents(parents.length);

        for (uint256 i = 0; i < parents.length; i++) {
            if (!_batches[parents[i]].exists) revert UnknownParent(parents[i]);
            _parentsOf[batchId].push(parents[i]);
        }

        _batches[batchId] = Batch({
            dataHash:    dataHash,
            parentsHash: parentsHash,
            submitter:   msg.sender,
            recordedAt:  uint64(block.timestamp),
            stage:       stage,
            exists:      true
        });

        emit BatchRegistered(batchId, stage, msg.sender, dataHash, uint64(block.timestamp));

        if (defectRateBp > DEFECT_THRESHOLD_BP) {
            emit QualityAlert(batchId, defectRateBp);
        }
    }

    /// @notice 오프체인 원본으로 재계산한 해시를 대조한다.
    function verify(bytes32 batchId, bytes32 recomputedHash)
        external view
        returns (bool ok, bytes32 onChainHash, uint64 recordedAt, address submitter)
    {
        Batch storage b = _batches[batchId];
        if (!b.exists) revert BatchNotFound(batchId);
        return (b.dataHash == recomputedHash, b.dataHash, b.recordedAt, b.submitter);
    }

    function getBatch(bytes32 batchId) external view returns (Batch memory) {
        Batch storage b = _batches[batchId];
        if (!b.exists) revert BatchNotFound(batchId);
        return b;
    }

    function getParents(bytes32 batchId) external view returns (bytes32[] memory) {
        return _parentsOf[batchId];
    }
}
```

### 6.3 설계 결정 기록

| 결정 | 근거 |
|---|---|
| 수정 함수를 **아예 만들지 않음** | R1. 존재하지 않는 함수는 공격 표면도 아니다 |
| `parents` 배열을 온체인에 저장 | 사슬 무결성 검증(R3)을 컨트랙트가 강제 |
| 부모 상한 8개 | 가스 상한 방어. 초과분은 `parentsHash`로 무결성 유지 |
| `defectRateBp`를 basis point 정수로 | Solidity에 부동소수점 없음 |
| upgradeable 패턴 미사용 | 업그레이드 가능 = 수정 가능. 프로젝트 취지에 정면 배치 |

### 6.4 테스트 계획 (Hardhat)

| 테스트 | 기대 |
|---|---|
| 동일 batchId 재등록 | `BatchAlreadyExists` revert |
| 타 단계 조직이 등록 시도 | `WrongStage` revert |
| 미등록 부모 참조 | `UnknownParent` revert |
| 부모 9개 전달 | `TooManyParents` revert |
| 정상 등록 후 verify(원본) | `ok == true` |
| **1바이트 변조 후 verify** | `ok == false` ← 핵심 테스트 |
| 비권한 계정 grantRegistrar | `NotAdmin` revert |

---

## 7. 컴포넌트별 상세 설계

### 7.1 Replayer

**책임**: 정적 CSV를 시간축대로 Kafka에 재생한다.

```
입력:  Bosch train_numeric.csv + train_date.csv (조인)
정렬:  라인별 최초 스테이션 진입 시각 오름차순
출력:  Kafka 토픽 line.a / line.b / line.c / line.d
배속:  환경변수 SPEED_FACTOR (기본 1000x, 데모 시 조정)
```

- 실제 3개월 분량을 데모 3분에 재생
- 정지·재개·특정 시점 점프 지원 (데모 중 되감기 필요)
- 실무 표준 기법인 shadow replay와 동일하므로 발표에서 그대로 설명한다

### 7.2 Spark Structured Streaming

**책임**: 스트림을 배치로 묶고 품질 증명서를 생성한다.

```
readStream(kafka)
  → 스키마 파싱
  → watermark(1 min)
  → window(tick 기준 tumbling)
  → groupBy(line, window)
  → agg(평균/표준편차/불량률/제품수)
  → 위험도 예측 모델 적용 (broadcast 모델)
  → 부모 배치 조회 (Postgres lookup)
  → 품질 증명서 JSON 생성 (canonical)
  → foreachBatch: Postgres 저장 + Neo4j 저장 + Anchor Queue 발행
```

**주의**: `foreachBatch` 안에서 체인 트랜잭션을 직접 보내지 않는다. 큐에만 넣는다. 체인 지연이 스트리밍을 막으면 안 된다.

### 7.3 Anchor Worker

**책임**: 큐를 소비해 온체인에 기록한다.

```
1. 큐에서 batchId 수신
2. Postgres에서 증명서 JSON 로드
3. canonical 직렬화 → keccak256
4. 부모 목록 조회 → 상위 8개 선별, parentsHash 계산
5. registerBatch() 전송 (조직별 지갑으로 서명)
6. receipt 수신 → tx_hash, block_number, anchored_at 업데이트
```

- 실패 시 지수 백오프 재시도 (최대 5회)
- nonce 충돌 방지: 조직별 지갑마다 단일 워커 스레드
- 4개 조직 = 4개 지갑. 개인키는 `.env`로 관리하며 **저장소에 커밋하지 않는다**

### 7.4 백엔드 (FastAPI)

**책임**: 조회·검증·역추적 API 제공.

계층 분리:
```
routers/     HTTP 경계
services/    비즈니스 로직
repositories/ Postgres · Neo4j · 체인 접근
common/      canonical.py (해시 규칙 단일 구현체)
```

### 7.5 프론트엔드 (React)

화면 4개. 그래프 시각화는 Cytoscape.js.

---

## 8. API 명세

| 메서드 | 경로 | 설명 |
|---|---|---|
| `GET` | `/api/stream/live` | SSE. 실시간 배치 등록 이벤트 |
| `GET` | `/api/batches` | 배치 목록 (필터: stage, 기간, 위험도) |
| `GET` | `/api/batches/{batchId}` | 배치 상세 + 증명서 + 온체인 메타 |
| `POST` | `/api/batches/{batchId}/verify` | **해시 검증** |
| `GET` | `/api/trace/upstream/{productId}` | 역추적 (원인 후보) |
| `GET` | `/api/trace/downstream/{batchId}` | 영향 범위 (리콜 대상) |
| `GET` | `/api/risk/top` | 위험 배치 Top-N |
| `POST` | `/api/demo/tamper` | **데모용 변조 트리거** |

### 검증 API 응답 예시

```json
{
  "batchId": "B-L1-004217",
  "verified": false,
  "onChain": {
    "dataHash":    "0x7a3f...b21c",
    "blockNumber": 1284591,
    "recordedAt":  "2026-03-14T09:22:41Z",
    "submitter":   "0xB0b...",
    "txHash":      "0x9d1c..."
  },
  "recomputedHash": "0x91e2...4d0a",
  "diff": [
    { "field": "metrics.moldTemp_mean", "onChainValue": "232.4000", "currentValue": "228.0000" }
  ]
}
```

> `diff` 필드가 데모의 설득력을 만든다. "다르다"가 아니라 **"무엇이 어떻게 달라졌는지"** 를 보여준다.

### 데모용 변조 API

```json
POST /api/demo/tamper
{ "batchId": "B-L1-004217", "field": "metrics.moldTemp_mean", "newValue": "228.0000" }
```

Postgres의 `certificate` JSONB를 직접 수정한다. 온체인은 건드리지 않는다(못 한다). **이 엔드포인트는 데모 전용임을 코드 주석과 문서에 명시**하고, 발표에서도 "정상 앱 경로가 아니라 DB를 직접 조작하는 상황을 재현한 것"이라고 밝힌다.

---

## 9. 화면 명세

### 화면 1 — 실시간 모니터링

| 요소 | 내용 |
|---|---|
| 상단 | 4개 조직 카드 (처리량, 불량률, 최근 배치) |
| 중앙 | 실시간 배치 등록 타임라인 (SSE) |
| 우측 | 온체인 트랜잭션 로그 (txHash, 블록번호, 확정 표시) |
| 하단 | 처리 속도 지표 (events/sec) |

### 화면 2 — 배치 상세 + 검증 ★

| 요소 | 내용 |
|---|---|
| 좌측 | 증명서 원본 JSON 뷰어 |
| 우측 | 온체인 기록 (해시, 블록, 기록시각, 제출자 주소) |
| 중앙 하단 | **[검증] 버튼** |
| 검증 결과 | ✅ 일치 / ❌ 불일치 + 해시 대조 + 변경 필드 diff |

**시각 설계**: 검증 실패 시 화면 전체 톤이 붉게 전환된다. 이 장면이 프로젝트 전체를 파는 순간이므로 시각적 임팩트를 최우선으로 둔다.

### 화면 3 — 역추적 그래프 ★

| 요소 | 내용 |
|---|---|
| 입력 | 불량 완제품 ID |
| 중앙 | 계보 그래프 (자식→부모 방향, 애니메이션 순차 전개) |
| 노드 | 조직별 색상, 불량률에 따라 크기·채도 변화 |
| 강조 | 원인 후보 노드 붉게 하이라이트 |
| 우측 | 원인 후보 순위표 (배치ID, 조직, 불량률, 홉 수) |

### 화면 4 — 영향 범위 + 예측 ★

| 요소 | 내용 |
|---|---|
| 상단 | **리콜 범위 비교** — 전체 리콜 N개 vs 정밀 리콜 M개, 축소율 % |
| 중앙 | 하류 확산 그래프 |
| 하단 | 위험 배치 Top-10 테이블 (위험도, 조직, 예상 영향 범위) |
| 액션 | [하류 조직 경보 발송] (모의) |

> **축소율 수치를 화면에서 가장 크게 표시한다.** 이 프로젝트가 돈으로 환산되는 유일한 지점이다.

---

## 10. 예측 모델 설계

### 10.1 문제 정의

상류(A·B사) 공정 데이터로 **하류에서 불량이 날 배치를 사전 식별**한다.

- 입력: A사·B사 배치의 집계 피처
- 출력: 해당 배치에서 파생될 제품의 불량 위험도 (0~1)

### 10.2 평가 지표 — 정확도를 쓰지 않는다

Bosch 불량률은 약 0.6%다. 전부 정상이라고 찍어도 정확도 99.4%가 나오므로 **정확도는 무의미하다.**

| 지표 | 정의 | 목표 |
|---|---|---|
| **Top-1% Recall** | 위험도 상위 1%에서 실제 불량을 잡은 비율 | **≥ 15%** (최소), 25% (목표) |
| **Lift @1%** | 무작위 대비 배수 | **≥ 15배** |
| MCC | 불균형 데이터 표준 지표 | 참고용 |
| PR-AUC | 정밀도-재현율 곡선 면적 | 참고용 |

**현장 언어로의 번역**:
> "전수검사가 불가능하니 상위 1%만 집중검사한다. 그 1%에 실제 불량의 몇 %가 들어있는가."

이 프레이밍은 실무 그대로이며 심사 방어가 쉽다.

### 10.3 모델 파이프라인

| 단계 | 도구 | 비고 |
|---|---|---|
| 피처 생성 | **Spark** (14.3GB 처리) | 분산 처리의 실질적 근거 |
| 학습 | **LightGBM** (단일 노드) | Spark MLlib에는 GBDT 계열이 약하다. 전처리는 분산, 학습은 로컬이 현실적 |
| 불균형 처리 | `scale_pos_weight`, 계층 샘플링 | 오버샘플링(SMOTE)은 이 규모에서 비효율 |
| 검증 | 시간 기반 분할 | 랜덤 분할은 시간 누수를 일으킨다 |
| 서빙 | 모델 파일 → Spark broadcast | 실시간 스코어링 |

### 10.4 실패 시 대비책

W5 종료까지 Top-1% Recall이 15%에 못 미치면:
1. 예측 화면을 **룰 기반 이상탐지**(관리도, 3σ 이탈)로 대체
2. 발표에서 지표를 숨기지 않고 "이 데이터의 난이도"로 정직하게 설명

**Act 5(예측)는 시연에서 가장 먼저 버릴 수 있는 부분이다.** 프로젝트의 성립 조건이 아니다.

---

## 11. 온톨로지 설계

### 11.1 범위 — ISA-95 전체를 하지 않는다

필요한 개념 **6개**만 발췌한다.

| 개념 | 설명 |
|---|---|
| `Organization` | 공급망 참여 조직 |
| `ProcessSegment` | 공정 단계 |
| `Equipment` | 설비·스테이션 |
| `MaterialLot` | 배치·원료 로트 |
| `QualityMetric` | 품질 측정 항목 |
| `Product` | 개별 제품 |

### 11.2 용어 매핑 — 온톨로지가 실제로 필요해지는 지점

| 출처 | 원시 용어 | 표준 개념 |
|---|---|---|
| Bosch | `L1_S24_F1578` | `MoldTemperature` |
| KAMP | `사출온도` | `MoldTemperature` |
| KAMP | `금형온도_1` | `MoldTemperature` |
| Bosch | `L0_S1_F28` | `MaterialViscosity` |

```cypher
(:SourceTerm {raw: "사출온도", source: "KAMP"})-[:MAPS_TO]->(:Concept {label: "MoldTemperature"})
(:SourceTerm {raw: "L1_S24_F1578", source: "Bosch"})-[:MAPS_TO]->(:Concept {label: "MoldTemperature"})
```

**데모 포인트**: 표준 개념으로 질의하면 출처가 다른 두 데이터가 한 번에 조회된다. 이것이 온톨로지를 "곁들인 장식"이 아니라 통합의 필수 요소로 만든다.

> Bosch 컬럼은 익명화되어 실제 물리 의미를 알 수 없으므로, 매핑 대상 컬럼은 **우리가 임의로 지정**한다. 이 사실을 문서와 발표에서 밝힌다. 숨기면 질문받았을 때 무너진다.

---

## 12. 기술 스택 확정

| 영역 | 선택 | 선정 이유 |
|---|---|---|
| 스마트컨트랙트 | Solidity 0.8.24 + Hardhat | 자료·툴링 압도적. Fabric은 환경 구축만 2주 소요 |
| 체인 | Hardhat 로컬 → Polygon Amoy 테스트넷 | 개발은 로컬, 데모는 실제 테스트넷(설득력) |
| 체인 연동 | **web3.py** | 백엔드를 Python으로 통일. ethers.js를 쓰면 언어가 갈린다 |
| 스트리밍 | Kafka (KRaft 모드) | Zookeeper 제거로 컨테이너 1개 절약 |
| 처리 | PySpark Structured Streaming | 14.3GB 처리 근거 |
| RDB | PostgreSQL 16 | JSONB로 증명서 원본 저장 |
| 그래프 | Neo4j 5 | 팀에 경험 있음 |
| 백엔드 | FastAPI | Spark·ML과 언어 통일 |
| 프론트 | React + Vite + TypeScript | — |
| 그래프 시각화 | Cytoscape.js | 계보 DAG 레이아웃 지원 |
| ML | LightGBM | 불균형 대용량 테이블 데이터 표준 |
| 인프라 | Docker Compose | — |

### 메모리 견적 (반드시 W1에 검증)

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

> **8GB 서버는 빠듯하고 16GB를 권장한다.** W1 첫 이틀 안에 실측하고, 미달이면 Spark를 스트리밍 전용 경량 설정으로 낮추거나 학습 작업을 팀원 로컬 PC로 분리한다.

---

## 13. 6주 일정과 역할 분담

### 역할 (5인 기준)

| 역할 | 담당 범위 |
|---|---|
| **D — 데이터/파이프라인** | Replayer, Kafka, Spark 스트리밍, 배치 생성 규칙 |
| **B — 블록체인/백엔드** | 컨트랙트, Anchor Worker, 검증 API |
| **G — 그래프/온톨로지** | Neo4j 모델링, 역추적·영향범위 질의, 용어 매핑 |
| **M — ML** | 피처 엔지니어링, 모델 학습·평가, 서빙 |
| **F — 프론트엔드** | 화면 4개, 그래프 시각화 |

> **B는 W3부터 여유가 생긴다.** 컨트랙트는 실제로 1~1.5주면 끝난다. W3 이후 백엔드 API 전반과 F 지원으로 재배치한다. 이 점을 미리 합의해 두지 않으면 인력이 논다.

### 주차별 계획

| 주차 | 목표 | 산출물 | 게이트 |
|---|---|---|---|
| **W1** | 리스크 검증 | Docker Compose 기동, Bosch 다운로드·EDA, 배치 재매핑 실증, 메모리 실측 | **배치 재매핑이 성립하는가 / 서버가 버티는가** — 여기서 막히면 주제 조정 |
| **W2** | 파이프라인 + 컨트랙트 | Replayer→Kafka→Spark→Postgres 관통, `BatchLedger.sol` + 테스트 전항목 통과 | 스트림 end-to-end 1건 관통 |
| **W3** | 앵커링 + 검증 | Anchor Worker, `/verify` API, canonical 해시 규칙 확정, Neo4j 계보 적재 | **1바이트 변조 탐지 성공** |
| **W4** | 추적 + 화면 | 역추적·영향범위 질의, 화면 1·2·3 | **Act 2·3 시연 가능** |
| **W5** | 예측 + 온톨로지 | 모델 학습·평가, 화면 4, 용어 매핑 | Top-1% Recall 측정치 확보 |
| **W6** | 통합·안정화 | 버그 수정, 데모 리허설 3회, **전체 시연 녹화**, 발표자료 | 리허설 3회 연속 성공 |

### 마일스톤 우선순위 (일정이 밀릴 때 버리는 순서)

```
버리는 순서 →  ① 화면1 실시간 모니터링   ② Act5 예측   ③ 온톨로지 매핑
절대 사수  →  Act2 위변조 적발 · Act3 역추적 · Act4 리콜 범위
```

---

## 14. 검증 가능한 성공 기준

"작동한다"가 아니라 측정 가능한 기준으로 정의한다.

| # | 기준 | 측정 방법 | 임계값 |
|---|---|---|---|
| S1 | 변조 탐지 | 증명서 임의 필드 1바이트 변조 후 verify | **100% 탐지** (자동 테스트 100회) |
| S2 | 해시 재현성 | 동일 증명서를 서로 다른 프로세스에서 해시 | **100% 일치** |
| S3 | 사슬 무결성 | 부모 미등록 상태로 자식 등록 시도 | **100% revert** |
| S4 | 역추적 응답 | 완제품 → 원인 후보 조회 | **2초 이내**, 5홉 이내 |
| S5 | 리콜 범위 축소 | 정밀 리콜 대상 / 전체 완제품 | **10% 이하** |
| S6 | 파이프라인 처리량 | Kafka→Spark→Postgres | **500 events/sec 이상** |
| S7 | 앵커링 지연 | 배치 생성 → 온체인 확정 | **30초 이내** |
| S8 | 예측 성능 | Top-1% Recall (홀드아웃) | **15% 이상** |
| S9 | 데모 안정성 | 전체 시연 리허설 | **3회 연속 무중단** |

**S1·S3·S5가 핵심이다.** 나머지가 미달이어도 프로젝트는 성립하지만, 이 셋이 깨지면 성립하지 않는다.

---

## 15. 리스크와 대응

| # | 리스크 | 확률 | 영향 | 대응 |
|---|---|---|---|---|
| R1 | **서버 메모리 부족** | 높음 | 높음 | W1 실측. 미달 시 Spark 경량화, 학습은 로컬 PC 분리 |
| R2 | **통합 비용 과소평가** | 높음 | 높음 | W2부터 매주 end-to-end 관통 유지. "각자 만들고 마지막에 합치기" 금지 |
| R3 | 배치 재매핑이 깨끗하게 안 나옴 | 중간 | 높음 | W1 검증 항목. 윈도우 크기 조정으로 대응. 최악 시 부모 관계를 제품 단위로 단순화 |
| R4 | 해시 불일치 버그 | 중간 | 높음 | canonical 구현을 **단일 모듈로 강제**. 생성·검증이 같은 함수 호출. 교차 프로세스 테스트를 W3 게이트로 |
| R5 | 예측 성능 미달 | 중간 | 낮음 | 지표를 Top-K로 설정. 미달 시 룰 기반 이상탐지로 대체 |
| R6 | Bosch 14.3GB 처리 부담 | 중간 | 중간 | Kaggle API로 다운로드. 개발 중에는 10% 샘플, 최종 측정만 전량 |
| R7 | **데모 당일 실패** | 중간 | 높음 | **전체 시연 녹화본 필수**. 라이브 흔들리면 즉시 영상 전환 |
| R8 | 블록체인 담당 유휴 | 높음 | 중간 | W3부터 백엔드 API로 재배치 (일정에 반영 완료) |
| R9 | 테스트넷 불안정 | 낮음 | 중간 | 로컬 Hardhat을 항상 병행 유지. 데모는 둘 중 살아있는 쪽 |

---

## 16. 데모 시나리오 (4분)

수사물 구조: **평상시 → 사건 → 조사 → 검거 → 예방**

### Act 0 — 훅 (20초, 슬라이드)

> "부품 하나에 균열이 생겼습니다. 원인이 어느 회사인지 몰라서 완성차 1,240대를 전부 리콜합니다.
> 데이터가 없어서가 아닙니다. 다들 데이터를 갖고 있는데, **서로를 못 믿어서**입니다."

### Act 1 — 평상시 (40초, 화면 1)

- 4개 공장 스트림 실시간 재생
- B사 배치 `B-L1-004217` 완료 → 증명서 자동 생성 → 트랜잭션 해시·블록번호 표시
- 멘트: *"원본은 각 사 서버에 남고, 원장에는 지문만 올라갑니다."*

### Act 2 — 위변조 적발 (60초, 화면 2) ★핵심

- 배치 상세: 성형온도 **232.4℃**, 상태 ✅ 검증됨
- *"6개월 뒤 불량이 터졌고, B사가 로그를 고친다고 해봅시다."*
- **터미널을 띄워 DB를 직접 수정** (`232.4 → 228.0`)
- [검증] 클릭

```
❌ 위변조 감지
원본 해시   0x7a3f…b21c   (블록 #1,284,591 / 2026-03-14 09:22 기록)
현재 해시   0x91e2…4d0a
불일치      metrics.moldTemp_mean   232.4000 → 228.0000
```

> DB를 직접 조작해서 보여주는 것이 핵심이다. "앱에서 막았다"가 아니라 **"DB 관리자여도 못 속인다"** 를 증명한다.

### Act 3 — 역추적 (60초, 화면 3) ★

- 불량 완제품 `#912045` → [원인 역추적]
- 그래프 순차 전개 (Act 2에서 본 배치가 경로 위에 나타난다):

```
D-L3-009012  ←  C-L2-000077  ←  B-L1-004217  ←  A-L0-002104 🔴
  (D사)          (C사)            (B사)          (A사 원료로트)
   정상           정상             정상           점도 이상치
```

- 결론: **A사 원료로트 `A-L0-002104`. 이 로트에서 파생된 배치의 불량률이 평균의 8배**
- 멘트: *"각 단계가 부모 배치를 온체인에 함께 기록했기 때문에 사슬이 끊기지 않습니다."*

### Act 4 — 리콜 범위 (40초, 화면 4) ★

- `A-L0-002104` 에서 [영향 범위 조회] → 하류로 그래프가 퍼진다

| 구분 | 개수 |
|---|---|
| 전체 리콜 (기존 방식) | 1,240 |
| **정밀 리콜 (역추적)** | **37** |
| 축소율 | **97%** |

> 축소율을 화면에서 가장 크게 표시한다. 이 프로젝트가 금액으로 환산되는 유일한 지점이다.
> (실제 수치는 데이터에서 산출되며, 위 값은 예시다.)

### Act 5 — 예방 (30초, 화면 4)

- 위험 배치 Top-10. *"이 중 3개는 아직 불량이 안 났습니다. 하류에 사전 통보됩니다."*
- 마무리: *"사후 추적에서 사전 차단으로."*

### 기술 증명 대응표

| 장면 | 증명 대상 |
|---|---|
| Act 1 | Kafka·Spark 분산 스트리밍, 14.3GB 실데이터 |
| **Act 2** | **블록체인의 존재 이유** |
| Act 3 | 온톨로지·지식그래프 |
| Act 4 | 그래프 탐색의 실질 가치 |
| Act 5 | 예측 모델 |

---

## 17. 범위 밖 (YAGNI)

의도적으로 **하지 않는다.** 질문받으면 "범위 밖으로 명시적으로 제외했다"고 답한다.

| 제외 항목 | 이유 |
|---|---|
| 토큰·코인 이코노미 | 본질과 무관. 오히려 주제를 흐린다 |
| 영지식증명(ZKP) | 6주에 불가능. 프라이버시는 해시 앵커링으로 충분히 확보 |
| 연합학습 | 별도 프로젝트 규모 |
| 다중 노드 컨센서스 튜닝 | 테스트넷/로컬로 충분 |
| 컨트랙트 업그레이드 패턴 | **수정 가능성 = 프로젝트 취지 부정** |
| 실제 지갑 연동(MetaMask 로그인) | 조직 지갑은 백엔드가 관리. 사용자 로그인과 무관 |
| 모바일 대응 | 데모는 데스크톱 |
| 실시간 알림(이메일·SMS) | 화면 내 표시로 대체 |

---

## 부록 A — 첫 주 착수 체크리스트

- [ ] Kaggle 계정 생성, Bosch 데이터 다운로드 (14.3GB, 시간 소요)
- [ ] KAMP 회원가입, 사출성형 데이터셋 확보
- [ ] 서버 사양 확인 및 메모리 실측
- [ ] Docker Compose 골격 (Kafka·Postgres·Neo4j·Hardhat) 기동
- [ ] `train_date.csv` 분석 → 배치 윈도우 크기 결정
- [ ] 배치 재매핑 프로토타입 → 부모 배치 개수 분포 확인 (**8개 상한이 타당한지 검증**)
- [ ] 불량률·라인별 통과율 기초 통계
- [ ] 팀 역할 확정 및 W3 이후 B 재배치 합의

## 부록 B — 미결정 사항

| 항목 | 결정 시점 |
|---|---|
| 배치 윈도우 크기 (제품 50~200개) | W1 실측 후 |
| 온체인 부모 상한 8개의 타당성 | W1 재매핑 검증 후 |
| Polygon Amoy 사용 여부 (로컬만으로 갈지) | W3 |
| KAMP 접붙이기 실행 여부 | W5 (일정 여유 있을 때만) |
| 프로젝트 정식 명칭 | W2 |
