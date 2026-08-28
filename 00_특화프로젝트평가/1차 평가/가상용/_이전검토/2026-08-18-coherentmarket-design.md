# CoherentMarket — 논리 일관성 예측시장 설계 문서

> **가칭**: CoherentMarket
> **작성일**: 2026-08-18
> **상태**: 설계 확정 대기
> **기간**: 6주 / SSAFY 특화·공통 프로젝트
> **주제 조사 문서**: `subject.md` (후보 1의 상세 전개)

---

## 목차

1. [한 줄 정의와 축 배분](#1-한-줄-정의와-축-배분)
2. [문제 — 구체 사례](#2-문제--구체-사례)
3. [핵심 아이디어 — 순서형 결과공간](#3-핵심-아이디어--순서형-결과공간)
4. [CoherentAMM 설계 (블록체인 메인)](#4-coherentamm-설계-블록체인-메인)
5. [기존 방식과의 차이](#5-기존-방식과의-차이)
6. [논리 관계 그래프](#6-논리-관계-그래프)
7. [외부 시장 비일관성 탐지](#7-외부-시장-비일관성-탐지)
8. [차익 실현 가능성 평가](#8-차익-실현-가능성-평가)
9. [데이터 파이프라인](#9-데이터-파이프라인)
10. [예측 모델](#10-예측-모델)
11. [API 명세](#11-api-명세)
12. [화면 명세](#12-화면-명세)
13. [기술 스택](#13-기술-스택)
14. [6주 일정과 역할 분담](#14-6주-일정과-역할-분담)
15. [검증 가능한 성공 기준](#15-검증-가능한-성공-기준)
16. [리스크와 대응](#16-리스크와-대응)
17. [데모 시나리오](#17-데모-시나리오)
18. [범위 밖 (YAGNI)](#18-범위-밖-yagni)

---

## 1. 한 줄 정의와 축 배분

### 한 줄 정의

> 논리적으로 중첩된 예측시장들을 **하나의 순서형 결과공간으로 묶어**, 모순된 가격이 **구조적으로 발생할 수 없는 온체인 AMM**을 구현하고, 동시에 실제 Polymarket 시장을 실시간 감시해 **기존 시장의 비일관성을 탐지·계량화**한다.

### 축 배분 (블록체인 메인)

| 축 | 역할 | 비중 |
|---|---|---|
| **블록체인** | **CoherentAMM 컨트랙트** — 순서형 LMSR, 온체인 가격 계산, 정산. 프로젝트의 기술적 핵심 | **40%** |
| **빅데이터(분산)** | Polymarket 수천 시장 × 오더북 실시간 스트림, 위반 탐지, 백테스트 | **25%** |
| **논리 관계 그래프** | 시장 간 포함·배타 관계 추출 및 관리 (온톨로지 경량 적용) | **20%** |
| **예측 모델** | 브래킷 시뮬레이션 → 자체 확률 vs 시장 가격 | **15%** |

> 사용자 요청에 따라 **온톨로지 비중을 낮추고 블록체인을 메인으로 재배치**했다.
> 관계 그래프는 여전히 필요하지만, 형식 온톨로지(OWL/SHACL) 수준이 아니라 **실용적 관계 스키마**로 축소한다.

---

## 2. 문제 — 구체 사례

Polymarket에 이런 시장들이 **서로 다른 이벤트로** 동시에 존재한다고 하자.

```
시장 A: "다저스, 월드시리즈 우승"     22%
시장 B: "다저스, 월드시리즈 진출"     19%   ← 논리적으로 불가능
시장 C: "다저스, NLCS 진출"           41%
```

**우승하려면 반드시 진출해야 한다.** 따라서 `P(우승) ≤ P(진출)`이어야 하는데 22% > 19%다.

이건 의견 차이가 아니라 **논리적 오류**다.

### 왜 방치되는가

| 원인 | 설명 |
|---|---|
| 시장이 별도 생성됨 | A와 B는 다른 이벤트로 등록되어 negRisk 대상이 아님 |
| **관계가 시스템에 기록되어 있지 않음** | 플랫폼은 A와 B가 논리적으로 연결됐다는 사실을 **모른다** |
| 사람이 다 못 봄 | 수천 개 시장이 동시 운영 |

### 무위험 차익이 성립한다

위 상황에서:

```
전략:  "우승 NO" 1주 매수  +  "진출 YES" 1주 매수
비용:  (1 − 0.22) + 0.19 = 0.97
```

결과별 수익:

| 실제 결과 | 우승 NO | 진출 YES | 합계 |
|---|---|---|---|
| 우승함 | 0 | 1 | **1** |
| 진출했으나 우승 실패 | 1 | 1 | **2** |
| 진출 실패 | 1 | 0 | **1** |

**최소 수익 1.00 > 비용 0.97 → 무위험 3%.**

일반식: `비용 = (1 − p_우승) + p_진출 < 1 ⟺ p_진출 < p_우승`

> 즉 **포함 관계가 깨진 순간이 곧 무위험 차익 기회**다. 우리 탐지기가 찾는 것이 정확히 이 조건이다.

### 선행 연구가 알려준 규모

**「Unravelling the Probabilistic Forest」**(arXiv:2508.03474, AFT 2025):

| 항목 | 수치 |
|---|---|
| 분석한 Polymarket 입찰 | **8,600만 건** |
| 발견한 논리 의존 시장 쌍 | **13쌍** |
| 실제 차익 실현 | 5쌍 / $95,157 |
| 조합 차익이 전체 차익에서 차지한 비중 | **0.24%** |

8,600만 건에서 13쌍. **관계를 기술한 지식 체계가 없기 때문**이다.

---

## 3. 핵심 아이디어 — 순서형 결과공간

### 3.1 발상

기존 접근은 "이진 시장 여러 개를 만든 뒤, 가격이 제약을 위반하는지 **검사**한다"였다.
검사는 사후 대응이고, 외부 충격으로 언제든 다시 깨진다.

**우리 접근: 애초에 위반이 표현 불가능한 상태공간을 쓴다.**

### 3.2 MLB 포스트시즌 예시

한 팀의 최종 도달 지점은 **상호배타이고 완전한** 사건들로 분할된다.

| 상태 | 의미 |
|---|---|
| ω₁ | 와일드카드에서 탈락 |
| ω₂ | 디비전시리즈(NLDS)에서 탈락 |
| ω₃ | 리그챔피언십(NLCS)에서 탈락 |
| ω₄ | 월드시리즈 진출했으나 패배 |
| ω₅ | **월드시리즈 우승** |

`Σ p(ωᵢ) = 1`, 서로 겹치지 않는다.

### 3.3 이진 시장은 이 공간의 "상위집합"이다

사람들이 실제로 거래하는 시장들을 위 상태로 표현하면:

| 이진 시장 | 대응 상태 집합 | 가격 |
|---|---|---|
| "NLDS 진출" | {ω₂, ω₃, ω₄, ω₅} | p₂+p₃+p₄+p₅ |
| "NLCS 진출" | {ω₃, ω₄, ω₅} | p₃+p₄+p₅ |
| "WS 진출" | {ω₄, ω₅} | p₄+p₅ |
| "WS 우승" | {ω₅} | p₅ |

이 집합들은 **중첩된 사슬**을 이룬다:

```
{ω₅} ⊂ {ω₄,ω₅} ⊂ {ω₃,ω₄,ω₅} ⊂ {ω₂,ω₃,ω₄,ω₅}
 우승  ⊂   WS진출  ⊂   NLCS진출  ⊂   NLDS진출
```

### 3.4 그래서 포함 관계가 자동 성립한다

```
p(우승) = p₅
        ≤ p₄+p₅        = p(WS진출)
        ≤ p₃+p₄+p₅     = p(NLCS진출)
        ≤ p₂+p₃+p₄+p₅  = p(NLDS진출)
```

**확률이 음수가 아닌 한, 부등식이 깨질 수 없다.**

> **검사하지 않는다. 구조가 보장한다.**
> 이것이 프로젝트의 기술적 정체성이다.

### 3.5 계산 복잡도 회피

조합 예측시장의 일반형은 **#P-hard**다(Chen & Pennock, ACM EC 2008). 임의의 논리식을 다루면 가격 계산이 불가능해진다.

우리는 **결과공간을 "전순서 사슬"로 제한**한다. 그러면:

| | 일반 조합 시장 | 우리 (순서형) |
|---|---|---|
| 상태 수 | 2ⁿ | **n+1** |
| 가격 계산 | #P-hard | **O(n)** |
| 온체인 실행 | 불가능 | **가능** |

토너먼트 5라운드 → 상태 6개. 온체인에서 충분히 계산된다.

---

## 4. CoherentAMM 설계 (블록체인 메인)

### 4.1 시장 조성 함수 — LMSR

Hanson의 로그 시장 스코어링 규칙을 순서형 결과공간에 적용한다.

**비용 함수**
```
C(q) = b · ln( Σᵢ exp(qᵢ / b) )
```
- `qᵢ` : 상태 ωᵢ에 대해 발행된 주식 수
- `b`  : 유동성 파라미터

**가격 (한계비용)**
```
pᵢ = ∂C/∂qᵢ = exp(qᵢ/b) / Σⱼ exp(qⱼ/b)
```

성질:
- `Σ pᵢ = 1` 자동 보장
- `pᵢ > 0` 항상
- **최대 손실 = b · ln(n)** — 조성자 손실이 유계

**거래 비용**: 상태 `q → q'` 이동 시 `C(q') − C(q)`

### 4.2 이진 시장 ↔ 상태공간 매핑

사용자는 여전히 익숙한 이진 시장을 거래한다. 내부에서만 상태공간으로 변환된다.

| 사용자 행위 | 내부 연산 |
|---|---|
| "WS우승 YES" k주 매수 | `q₅ += k` |
| "WS진출 YES" k주 매수 | `q₄ += k, q₅ += k` |
| "NLCS진출 YES" k주 매수 | `q₃ += k, q₄ += k, q₅ += k` |
| "WS우승 NO" k주 매수 | `q₁ += k, q₂ += k, q₃ += k, q₄ += k` |

일반화: 이진 시장 `M`이 상위집합 `U(M) ⊆ Ω`에 대응할 때
- YES k주 → `∀ω ∈ U(M): q_ω += k`
- NO  k주 → `∀ω ∉ U(M): q_ω += k`

YES + NO를 각 1주씩 보유하면 결과와 무관하게 정확히 1을 받는다. 정합적이다.

**표시 가격**: `p(M) = Σ_{ω ∈ U(M)} p_ω`

### 4.3 컨트랙트 구조

```solidity
// SPDX-License-Identifier: MIT
pragma solidity ^0.8.24;

import { UD60x18, ud, exp, ln, unwrap } from "@prb/math/src/UD60x18.sol";

/// @notice 순서형 결과공간 위의 LMSR 예측시장.
///         중첩 시장 간 포함 관계가 상태공간 구조로 보장된다.
contract CoherentAMM {

    struct Chain {
        uint8    n;             // 상태 개수
        uint256  b;             // 유동성 파라미터 (18 decimals)
        uint256  resolvedState; // 정산된 상태 인덱스
        bool     resolved;
        string   label;
    }

    // chainId => 상태별 발행량
    mapping(bytes32 => uint256[]) private _q;
    mapping(bytes32 => Chain)     public  chains;

    // chainId => marketIndex => 상위집합 시작 인덱스
    // 사슬 구조이므로 "threshold 이상의 상태"로 표현 가능
    mapping(bytes32 => uint8[])   public  thresholds;

    // 보유 포지션: user => chainId => stateIndex => 수량
    mapping(address => mapping(bytes32 => mapping(uint8 => uint256))) public shares;

    IERC20 public immutable collateral;   // USDC 등

    event ChainCreated(bytes32 indexed chainId, uint8 n, uint256 b, string label);
    event Traded(
        address indexed trader, bytes32 indexed chainId,
        uint8 marketIdx, bool isYes, uint256 amount, uint256 cost
    );
    event Resolved(bytes32 indexed chainId, uint256 state);

    error ChainExists();
    error ChainNotFound();
    error AlreadyResolved();
    error NotResolved();
    error InvalidMarket();

    /// @notice 중첩 시장 사슬을 생성한다.
    /// @param thresholdList 각 이진 시장의 하한 상태 인덱스 (오름차순)
    ///        예) MLB: [1,2,3,4] = NLDS진출, NLCS진출, WS진출, 우승
    function createChain(
        bytes32 chainId, uint8 n, uint256 b,
        uint8[] calldata thresholdList, string calldata label
    ) external {
        if (chains[chainId].n != 0) revert ChainExists();

        chains[chainId] = Chain({
            n: n, b: b, resolvedState: 0, resolved: false, label: label
        });

        uint256[] storage q = _q[chainId];
        for (uint8 i = 0; i < n; i++) q.push(0);   // 균등 초기 가격

        for (uint256 i = 0; i < thresholdList.length; i++) {
            thresholds[chainId].push(thresholdList[i]);
        }
        emit ChainCreated(chainId, n, b, label);
    }

    /// @notice LMSR 비용 함수 C(q) = b·ln(Σ exp(qᵢ/b))
    function _cost(bytes32 chainId, uint256[] memory q) internal view returns (uint256) {
        uint256 b = chains[chainId].b;
        UD60x18 sum = ud(0);
        for (uint256 i = 0; i < q.length; i++) {
            sum = sum.add(exp(ud(q[i]).div(ud(b))));
        }
        return unwrap(ln(sum).mul(ud(b)));
    }

    /// @notice 이진 시장 하나를 거래한다. 내부적으로 상태 벡터를 갱신한다.
    function trade(bytes32 chainId, uint8 marketIdx, bool isYes, uint256 amount)
        external returns (uint256 cost)
    {
        Chain storage c = chains[chainId];
        if (c.n == 0)     revert ChainNotFound();
        if (c.resolved)   revert AlreadyResolved();
        if (marketIdx >= thresholds[chainId].length) revert InvalidMarket();

        uint256[] storage q = _q[chainId];
        uint256[] memory  qNew = new uint256[](c.n);
        for (uint8 i = 0; i < c.n; i++) qNew[i] = q[i];

        uint8 t = thresholds[chainId][marketIdx];

        // YES = 상태 t 이상,  NO = 상태 t 미만
        for (uint8 i = 0; i < c.n; i++) {
            bool inUpperSet = (i >= t);
            if (inUpperSet == isYes) {
                qNew[i] += amount;
                shares[msg.sender][chainId][i] += amount;
            }
        }

        cost = _cost(chainId, qNew) - _cost(chainId, q);
        collateral.transferFrom(msg.sender, address(this), cost);

        for (uint8 i = 0; i < c.n; i++) q[i] = qNew[i];

        emit Traded(msg.sender, chainId, marketIdx, isYes, amount, cost);
    }

    /// @notice 이진 시장의 현재 가격 = 상위집합 상태 확률의 합
    function priceOf(bytes32 chainId, uint8 marketIdx) external view returns (uint256) {
        Chain storage c = chains[chainId];
        uint256[] storage q = _q[chainId];
        uint8 t = thresholds[chainId][marketIdx];

        UD60x18 denom = ud(0);
        UD60x18 numer = ud(0);
        for (uint8 i = 0; i < c.n; i++) {
            UD60x18 e = exp(ud(q[i]).div(ud(c.b)));
            denom = denom.add(e);
            if (i >= t) numer = numer.add(e);
        }
        return unwrap(numer.div(denom));
    }

    function resolve(bytes32 chainId, uint8 state) external {
        // 데모에서는 관리자 계정. 실제로는 오라클.
        Chain storage c = chains[chainId];
        if (c.resolved) revert AlreadyResolved();
        c.resolved = true;
        c.resolvedState = state;
        emit Resolved(chainId, state);
    }

    function redeem(bytes32 chainId) external {
        Chain storage c = chains[chainId];
        if (!c.resolved) revert NotResolved();
        uint256 payout = shares[msg.sender][chainId][uint8(c.resolvedState)];
        shares[msg.sender][chainId][uint8(c.resolvedState)] = 0;
        collateral.transfer(msg.sender, payout);
    }
}
```

### 4.4 온체인 고정소수점 수학

`exp`와 `ln`은 Solidity 기본 연산이 아니다. **PRBMath**(`UD60x18`)를 사용한다.

| 항목 | 값 |
|---|---|
| 라이브러리 | `@prb/math` — `UD60x18` (18 decimals 고정소수점) |
| `exp` 가스 | 약 1,500~3,000 |
| `ln` 가스 | 약 2,000~4,000 |
| 거래 1회 (n=6) | `exp` 12회 + `ln` 2회 ≈ **40,000~60,000 gas** |
| Polygon 기준 비용 | 사실상 무시 가능 |

> **오버플로 방어**: `qᵢ/b`가 커지면 `exp`가 폭발한다. `b`를 충분히 크게 잡고, 단일 거래 수량 상한을 둔다. W3 테스트 항목.

### 4.5 최대 손실 유계 증명

LMSR의 조성자 최대 손실은 `b · ln(n)`이다. 상태 6개, `b = 1000 USDC`면 최대 손실 약 **1,792 USDC**로 유계다. 데모에서는 테스트넷 토큰을 쓴다.

### 4.6 오라클

| 항목 | 결정 |
|---|---|
| 데모 | 관리자 계정이 `resolve()` 호출 |
| 근거 데이터 | MLB 공식 결과 (수동 입력) |
| 확장 | Chainlink / UMA optimistic oracle (**범위 밖으로 명시**) |

> 오라클 신뢰 문제는 이 프로젝트의 주제가 아니다. 질문받으면 "결과 확정은 기존 오라클 인프라에 위임하며, 저희 기여는 가격 구조에 있습니다"라고 답한다.

---

## 5. 기존 방식과의 차이

### 5.1 Polymarket negRisk와 직교한다

| | negRisk (기존) | **CoherentAMM (우리)** |
|---|---|---|
| 다루는 축 | **팀 축** — 같은 라운드에서 누가 이기나 | **라운드 축** — 같은 팀이 어디까지 가나 |
| 관계 유형 | 상호배타 (분할) | **중첩 포함** (사슬) |
| 제약 | `Σ pᵢ ≤ 1` | `p(우승) ≤ p(진출) ≤ …` |
| 적용 범위 | 사전 정의된 이벤트 그룹 내부 | **서로 다른 이벤트로 등록된 시장 간** |
| 구현 여부 | ✅ 이미 있음 (자본효율 9.5배) | ❌ **아무도 안 함** |

> **"negRisk가 이미 하지 않나요?"에 대한 답이 이 표다.**
> negRisk는 팀 간 배타를 다루고, 우리는 라운드 간 중첩을 다룬다. 축이 직교하므로 **경쟁이 아니라 보완**이다.

### 5.2 두 축을 동시에 다루면?

팀 × 라운드 2차원 격자가 되어 상태 수가 조합적으로 폭발한다. **범위 밖으로 명시적 제외**한다(#P-hard 영역).

---

## 6. 논리 관계 그래프

> 온톨로지 비중을 낮추라는 요구에 따라 **형식 온톨로지(OWL/SHACL) 대신 실용적 관계 스키마**로 축소한다.

### 6.1 최소 스키마

```cypher
(:Entity   {type:"Team", name:"Dodgers", league:"MLB"})
(:Stage    {name:"WorldSeriesWin", ordinal:5, tournament:"MLB2026"})
(:Market   {polyId, question, price, volume, endDate})

(:Market)-[:ABOUT_ENTITY]->(:Entity)
(:Market)-[:AT_STAGE]->(:Stage)
(:Stage)-[:PRECEDES]->(:Stage)          // 라운드 순서
(:Market)-[:IMPLIES {source, confidence}]->(:Market)
(:Market)-[:MUTEX_WITH]->(:Market)
```

핵심은 `Stage.ordinal` 하나다. **순서만 알면 포함 관계가 자동으로 나온다.**

```
같은 Entity + ordinal(A) > ordinal(B)  ⟹  Market_A IMPLIES Market_B
```

### 6.2 관계 추출 (3단계 하이브리드)

LLM 단독 접근이 62% 실패한다는 실증이 있으므로, **규칙을 1차로 두고 LLM은 보조**로 쓴다.

| 단계 | 방법 | 신뢰도 | 커버리지 |
|---|---|---|---|
| 1 | **규칙 기반** — 토너먼트 스키마에서 자동 도출 | 1.0 | 구조화된 종목 |
| 2 | **LLM 파싱** — 시장 질문 텍스트에서 (엔티티, 라운드) 추출 | 0.5~0.9 | 비정형 질문 |
| 3 | **형식 검증** — 과거 결과 데이터에 대입해 반례 검사 | — | 2단계 필터링 |

**3단계가 핵심 차별점이다.** LLM이 "A는 B를 함의한다"고 주장하면, 과거 시즌 데이터에서 `A는 참인데 B는 거짓`인 사례를 찾는다. 하나라도 있으면 관계를 기각한다.

### 6.3 정답 라벨 확보 — negRisk 활용

> Polymarket이 이미 negRisk로 묶어둔 그룹은 **검증된 상호배타 관계**다.
> 우리 추출기를 negRisk 그룹에 돌려 **재현율을 측정**할 수 있다. 별도 라벨링 없이 정량 평가가 가능하다.

---

## 7. 외부 시장 비일관성 탐지

### 7.1 위반 조건

관계 그래프의 각 `IMPLIES(A → B)`에 대해:

```
위반  ⟺  p_A > p_B + ε
위반량 δ = p_A − p_B
```

`ε`는 호가 단위·노이즈 흡수용 임계값(초기값 0.005).

MUTEX 집합 `S`에 대해:
```
위반  ⟺  Σ_{i∈S} pᵢ > 1 + ε
```

### 7.2 LP 기반 일관성 검사 (일반형)

관계가 여러 개 얽히면 쌍별 검사로 부족하다. 전체 제약 집합의 **실행 가능성(feasibility)** 을 LP로 판정한다.

```
변수:   x_ω ≥ 0  (잠재 상태 확률)
제약:   Σ x_ω = 1
        ∀ 시장 M:  Σ_{ω ∈ U(M)} x_ω = p_M
목적:   실행 가능해 (feasible) 존재?
```

실행 불가능하면 관측 가격 벡터를 설명하는 확률분포가 **존재하지 않는다** = 논리적 비일관.

- 도구: `scipy.optimize.linprog` 또는 OR-Tools
- 실행 불가일 때 **최소 위반 집합(IIS)** 을 추출해 원인을 지목

---

## 8. 차익 실현 가능성 평가

> 논문이 "62%가 수익으로 이어지지 않는다"고 지적한 지점을 **정면으로 계량화**한다.
> 단순 탐지기와 우리 시스템의 차이가 여기서 갈린다.

### 8.1 평가 항목

| 항목 | 계산 |
|---|---|
| 명목 차익 | `δ = p_A − p_B` |
| **체결 가능 수량** | 양쪽 오더북 깊이의 최솟값 |
| **슬리피지** | 오더북을 실제로 훑어 평균 체결가 산출 |
| 수수료 | 플랫폼 수수료 + Polygon 가스 |
| **자본 잠김** | 시장 해결일까지 남은 일수 |
| **연환산 수익률** | `(실현차익 / 투입자본) × (365 / 잠김일수)` |

### 8.2 판정 로직

```python
def evaluate(opportunity, books):
    qty = min(depth(books.A_no, price_limit),
              depth(books.B_yes, price_limit))
    if qty < MIN_QTY:
        return Verdict.ILLIQUID              # 유동성 부족

    cost = fill_cost(books.A_no, qty) + fill_cost(books.B_yes, qty)
    gross = qty * 1.0 - cost                 # 최소 수익 1.0/주
    net   = gross - fees(qty) - gas_cost()

    if net <= 0:
        return Verdict.UNPROFITABLE          # 슬리피지·수수료가 잠식

    days = (opportunity.end_date - now()).days
    apy  = (net / cost) * (365 / max(days, 1))
    return Verdict.EXECUTABLE, net, apy
```

### 8.3 산출물 — 우리 프로젝트의 정량적 기여

| 지표 | 의미 |
|---|---|
| 탐지 건수 | 논문의 13쌍 대비 |
| **ILLIQUID 비율** | 유동성 때문에 못 먹는 비율 |
| **UNPROFITABLE 비율** | 슬리피지·수수료가 잠식하는 비율 |
| **EXECUTABLE 비율** | 실제 실현 가능 |
| 평균 연환산 수익률 | 자본 효율 |

> **결과가 "대부분 실현 불가"로 나와도 성공이다.** 논문의 62% 실패율을 우리 데이터로 재현·설명한 것이 되기 때문이다.
> 정직한 음성 결과를 발표에서 그대로 제시한다.

---

## 9. 데이터 파이프라인

### 9.1 수집

| 데이터 | 경로 | 주기 |
|---|---|---|
| 시장 메타데이터 | Gamma API | 5분 |
| 오더북 스냅샷 | `GET clob.polymarket.com/book?token_id=` | **1~5초** |
| 실시간 체결·호가 | CLOB WebSocket | 스트림 |
| negRisk 그룹 | Gamma API | 1일 |
| 온체인 거래 | Polygon RPC | 블록 단위 |

공식 클라이언트: [`Polymarket/py-clob-client`](https://github.com/Polymarket/py-clob-client)

### 9.2 규모 추정

```
활성 시장 수         ≈ 2,000~5,000
오더북 스냅샷 주기    = 2초
일일 레코드          ≈ 2,000 × 43,200 = 8,640만 건/일
6주 누적            ≈ 36억 건
```

> **분산 처리의 근거가 데이터 규모로 증명된다.** "왜 Spark 썼나요"에 답할 필요가 없다.
> 실제로는 활성 시장만 필터링해 수집량을 조절한다.

### 9.3 처리 흐름

```
py-clob-client (Collector)
        ↓
     Kafka   토픽: markets / books / trades
        ↓
Spark Structured Streaming
   · 가격 정규화 (mid / best bid·ask)
   · 관계 그래프 조인 (broadcast)
   · 위반 탐지 (쌍별 + LP)
   · 실현가능성 평가 (오더북 깊이)
   · 예측 모델 스코어링
        ↓
  ┌─────┴──────┬───────────┐
  ▼            ▼           ▼
PostgreSQL   Neo4j      Alert Queue
시계열·위반   관계그래프
```

---

## 10. 예측 모델

### 10.1 브래킷 몬테카를로 시뮬레이션

포스트시즌은 시뮬레이션이 표준 접근이다.

```
1. 팀 강도 추정      Elo / 피타고리안 승률 / 최근 성적
2. 시리즈 승률 계산   홈·원정 어드밴티지 반영
3. 브래킷 10만 회 시뮬레이션
4. 각 팀의 상태 확률 분포 산출  →  ω₁…ω₅
```

**중요**: 이 모델은 **정의상 일관된 확률**을 출력한다. 시뮬레이션이 상태 분포를 직접 만들기 때문이다.

> 따라서 우리 모델 확률과 시장 가격의 괴리는 곧 **시장의 비일관성 척도**가 된다. 자연스럽게 연결된다.

### 10.2 평가

| 지표 | 용도 |
|---|---|
| **Brier score** | 모델 vs 시장 가격 예측력 비교 |
| 캘리브레이션(ECE) | 확률의 신뢰성 |
| **비일관성 vs 정확도 상관** | 아래 연구 질문 |

### 10.3 연구 질문

> **RQ: 논리적 비일관성이 큰 시장이 예측도 부정확한가?**

비일관성 지표(위반량 δ의 시계열 평균)와 최종 Brier score의 상관을 분석한다.
참이면 **비일관성이 시장 품질의 선행지표**로 쓰일 수 있다. 음성이어도 발표 가치가 있다.

---

## 11. API 명세

| 메서드 | 경로 | 설명 |
|---|---|---|
| `GET` | `/api/markets` | 감시 중인 시장 목록 |
| `GET` | `/api/chains` | 중첩 사슬 목록 (엔티티별) |
| `GET` | `/api/chains/{chainId}` | 사슬 상세 + 현재 가격 벡터 |
| `GET` | `/api/violations/live` | **실시간 위반 목록** (SSE) |
| `GET` | `/api/violations/{id}` | 위반 상세 + 논리 경로 설명 |
| `GET` | `/api/violations/{id}/feasibility` | **실현 가능성 평가 결과** |
| `GET` | `/api/graph/{entity}` | 관계 그래프 조회 |
| `GET` | `/api/forecast/{entity}` | 자체 모델 확률 분포 |
| `GET` | `/api/backtest/summary` | 백테스트 집계 (탐지·실현 비율) |
| `POST` | `/api/amm/chains` | **CoherentAMM 사슬 생성** |
| `POST` | `/api/amm/trade` | **AMM 거래 실행** |
| `GET` | `/api/amm/chains/{chainId}/prices` | AMM 현재 가격 |
| `POST` | `/api/amm/simulate` | **위반 재현 시도** (데모용) |

### 위반 응답 예시

```json
{
  "violationId": "v-20260918-0042",
  "type": "IMPLIES",
  "entity": "Dodgers",
  "markets": [
    { "role": "antecedent", "question": "Dodgers win World Series",
      "polyId": "0x...", "price": 0.22, "stage": 5 },
    { "role": "consequent", "question": "Dodgers reach World Series",
      "polyId": "0x...", "price": 0.19, "stage": 4 }
  ],
  "delta": 0.03,
  "explanation": "우승(ordinal 5)은 진출(ordinal 4)을 함의하므로 p(우승) ≤ p(진출) 이어야 함",
  "strategy": { "buy": ["WS우승 NO", "WS진출 YES"], "cost": 0.97, "minPayout": 1.00 },
  "feasibility": {
    "verdict": "UNPROFITABLE",
    "maxQty": 340, "slippage": 0.021, "fees": 0.004,
    "netPerShare": -0.001, "daysToResolve": 34
  },
  "detectedAt": "2026-09-18T14:22:31Z"
}
```

> `verdict: UNPROFITABLE` 이 나오는 것이 **정상이고 정직하다.** 논문의 62% 실패율이 우리 데이터로 재현되는 순간이다.

---

## 12. 화면 명세

### 화면 1 — 실시간 비일관성 맵 ★

| 영역 | 내용 |
|---|---|
| 중앙 | 엔티티 × 라운드 히트맵. 위반 셀이 붉게 점멸 |
| 상단 | 현재 위반 건수, 총 명목 차익, 실행 가능 건수 |
| 우측 | 위반 목록 (δ 내림차순) |
| 필터 | 종목·리그·실현가능성 판정별 |

### 화면 2 — 위반 상세 + 논리 경로 ★

| 영역 | 내용 |
|---|---|
| 상단 | 두 시장의 질문 텍스트와 현재 가격 |
| 중앙 | **사슬 시각화** — 라운드 순서 위에 가격을 꺾은선으로. 단조성이 깨진 구간 강조 |
| 하단 좌 | 논리 설명 (자연어) |
| 하단 우 | **차익 전략 + 결과별 수익표** |
| 최하단 | 실현 가능성 평가 상세 (오더북 깊이, 슬리피지, 순수익) |

### 화면 3 — CoherentAMM ★★

**블록체인 파트의 시연 화면.**

| 영역 | 내용 |
|---|---|
| 좌측 | 상태 확률 막대 (ω₁…ω₅), 합계 = 1.000 표시 |
| 중앙 | 이진 시장 4개의 현재 가격 — **항상 단조 감소** |
| 우측 | 거래 패널 (시장 선택, YES/NO, 수량, 예상 비용) |
| 하단 | **[위반 시도] 버튼** — 우승 가격을 진출보다 높이려 시도 |
| 결과 | 상태공간 구조상 **불가능함**을 시각적으로 표시 |
| 로그 | 온체인 트랜잭션 해시, 가스 사용량 |

### 화면 4 — 백테스트 · 연구 결과

| 영역 | 내용 |
|---|---|
| 상단 | 탐지 건수 vs 논문 13쌍 비교 |
| 중앙 | 판정 분포 파이차트 (EXECUTABLE / ILLIQUID / UNPROFITABLE) |
| 하단 좌 | negRisk 재현율 |
| 하단 우 | **비일관성 vs Brier score 산점도** (RQ) |

---

## 13. 기술 스택

| 영역 | 선택 | 이유 |
|---|---|---|
| 컨트랙트 | Solidity 0.8.24 + Hardhat | 자료·툴링 |
| **고정소수점 수학** | **PRBMath `UD60x18`** | `exp`/`ln` 온체인 계산 필수 |
| 체인 | Hardhat 로컬 → Polygon Amoy | 개발은 로컬, 데모는 테스트넷 |
| 체인 연동 | web3.py | 백엔드 언어 통일 |
| 데이터 수집 | `py-clob-client` | Polymarket 공식 |
| 스트리밍 | Kafka (KRaft) | 컨테이너 절약 |
| 처리 | PySpark Structured Streaming | 대규모 스냅샷 |
| RDB | PostgreSQL 16 + **TimescaleDB** | 가격 시계열 |
| 그래프 | Neo4j 5 | 관계 그래프 |
| LP 솔버 | SciPy / OR-Tools | 일관성 검사 |
| 백엔드 | FastAPI | — |
| 프론트 | React + Vite + TypeScript | — |
| 시각화 | Recharts + Cytoscape.js | 시계열 + 그래프 |
| 인프라 | Docker Compose | — |

### 메모리 견적 (W1 필수 검증)

| 서비스 | 예상 |
|---|---|
| Kafka | 1.0 GB |
| Spark | 2.0 GB |
| Neo4j | 1.0 GB |
| PostgreSQL + Timescale | 1.0 GB |
| Hardhat | 0.3 GB |
| FastAPI + Collector | 0.7 GB |
| 프론트 (dev) | 0.5 GB |
| **합계** | **약 6.5 GB** |

---

## 14. 6주 일정과 역할 분담

### 역할 (5인)

| 역할 | 담당 |
|---|---|
| **C — 컨트랙트** ⭐ | CoherentAMM, LMSR 수식, PRBMath, 가스 최적화, 테스트 |
| **D — 데이터/파이프라인** | Collector, Kafka, Spark, TimescaleDB |
| **G — 관계 그래프** | 스키마, 규칙 추출, LLM 파싱, 형식 검증, Neo4j |
| **A — 분석/모델** | LP 일관성 검사, 실현가능성 평가, 브래킷 시뮬레이션, 백테스트 |
| **F — 프론트엔드** | 화면 4개, 시각화 |

> **C가 프로젝트의 중심이다.** 블록체인이 메인 축이므로 가장 역량 있는 인원을 배치한다.
> C는 W4 이후 여유가 생기면 백엔드 API와 F를 지원한다.

### 주차별 계획

| 주차 | 목표 | 게이트 |
|---|---|---|
| **W1** | **리스크 검증** — Polymarket 수집 관통, 중첩 시장 실재 확인, LMSR 오프체인 프로토타입, 메모리 실측 | **실제 비일관 사례 1건 이상 발견** ← 생사 결정 |
| **W2** | 관계 스키마 + 규칙 추출, Kafka·Spark 골격, `CoherentAMM.sol` v1 (로컬) | 관계 자동 도출 50건 이상 / AMM 거래 1건 성공 |
| **W3** | LP 일관성 검사, 위반 탐지 스트리밍, AMM 테스트 전항목, PRBMath 오버플로 검증 | **위반 실시간 탐지 동작** |
| **W4** | 실현가능성 평가, 화면 1·2, AMM 테스트넷 배포, 화면 3 | **위반 → 전략 → 판정 관통** |
| **W5** | 브래킷 시뮬레이션, 백테스트, negRisk 재현율, RQ 상관 분석, 화면 4 | **정량 결과 확보** |
| **W6** | 통합·안정화, 리허설 3회, 시연 녹화, 발표자료 | 리허설 3회 연속 성공 |

### 밀릴 때 버리는 순서

```
버리는 순서 →  ① RQ 상관 분석   ② 브래킷 시뮬레이션   ③ LLM 관계 추출(규칙만 유지)
절대 사수  →  CoherentAMM 동작 · 실시간 위반 탐지 · 실현가능성 판정
```

---

## 15. 검증 가능한 성공 기준

| # | 기준 | 측정 | 임계값 |
|---|---|---|---|
| S1 | **AMM 단조성** | 무작위 거래 10,000회 후 가격 검사 | **위반 0건** |
| S2 | **AMM 확률 합** | 상태 확률 합 | **\|Σp − 1\| < 1e-9** |
| S3 | **최대 손실 유계** | 최악 시나리오 시뮬레이션 | **≤ b·ln(n)** |
| S4 | 가스 비용 | 거래 1회 | **≤ 150,000 gas** |
| S5 | PRBMath 안정성 | 극단 수량 거래 | **오버플로 revert 정상 동작** |
| S6 | **위반 탐지** | 실제 Polymarket 데이터 | **6주간 10건 이상 탐지** |
| S7 | **관계 추출 재현율** | negRisk 그룹 대비 | **≥ 80%** |
| S8 | 형식 검증 효과 | LLM 제안 중 기각 비율 측정 | **정량 보고** |
| S9 | 탐지 지연 | 가격 변동 → 알림 | **≤ 10초** |
| S10 | 파이프라인 처리량 | Kafka→Spark | **≥ 1,000 msg/sec** |
| S11 | 실현가능성 판정 | 판정 분포 산출 | **3개 범주 모두 사례 확보** |
| S12 | 데모 안정성 | 전체 리허설 | **3회 연속 무중단** |

**S1·S2·S6이 핵심이다.** 이 셋이 깨지면 프로젝트가 성립하지 않는다.

---

## 16. 리스크와 대응

| # | 리스크 | 확률 | 영향 | 대응 |
|---|---|---|---|---|
| **R1** | **중첩 시장이 Polymarket에 충분히 없음** | 중간 | **치명적** | **W1 최우선 검증.** 미달 시 ① 종목 확대(NFL·축구·정치) ② 과거 데이터 소급 ③ **AMM 중심으로 축 이동** (자체 시장만으로도 성립) |
| R2 | 비일관성 사례가 안 잡힘 | 중간 | 높음 | ε 임계값 조정, 오더북 mid 대신 best bid/ask 사용, 저유동성 시장 포함 |
| R3 | **PRBMath 오버플로** | 높음 | 높음 | `b` 충분히 크게, 단일 거래 상한, W3 퍼즈 테스트 |
| R4 | 가스 비용 초과 | 중간 | 중간 | 상태 수 n ≤ 6 제한, 루프 최적화, 필요 시 오프체인 계산 + 온체인 검증 |
| R5 | API 레이트리밋 | 중간 | 중간 | 수집 대상 시장 선별, 로컬 캐시, 백테스트는 저장분으로 |
| R6 | Semantic Trading 논문 유사성 지적 | 중간 | 중간 | **선제 인용 + 차별점 명시** — 그쪽은 관계 발견, 우리는 **구조적 강제 AMM** |
| R7 | 통합 비용 과소평가 | 높음 | 높음 | W2부터 매주 end-to-end 관통 유지 |
| R8 | 서버 메모리 | 높음 | 높음 | W1 실측 |
| **R9** | **실거래 유혹** | — | — | **실거래 절대 금지.** 페이퍼 트레이딩·백테스트만. 문서·발표·코드 주석에 명시 |
| R10 | 규제·윤리 지적 | 낮음 | 중간 | 학술 분석 목적, 공개 API, 실자금 미투입 |
| R11 | 데모 당일 실패 | 중간 | 높음 | **전체 시연 녹화본 필수** |

> **R1이 생사를 가른다.** 다행히 **R1이 현실화되어도 프로젝트는 살아남는다** — CoherentAMM(자체 시장) 자체가 독립적인 기여이기 때문이다. 감시 파트를 축소하고 AMM 설계·시뮬레이션으로 무게를 옮기면 된다.

---

## 17. 데모 시나리오 (4분)

### Act 0 — 훅 (30초, 슬라이드)

> "2026년 1분기, 예측시장 거래량이 **온체인 도박의 2.6배**를 기록했습니다. 366억 달러.
> NYSE 모회사가 Polymarket에 20억 달러를 투자했고, **일주일 전** CFTC는 긴급 권한을 발동해 Kalshi의 영업을 지켰습니다.
>
> 그런데 이 시장에는 **논리적으로 불가능한 가격**이 방치되어 있습니다."

### Act 1 — 문제 제시 (40초, 화면 1·2) ★

```
"다저스 월드시리즈 우승"   22%
"다저스 월드시리즈 진출"   19%
```

> "우승하려면 진출해야 합니다. **이건 의견 차이가 아니라 논리적 오류입니다.**
> 시스템이 두 시장이 연결되어 있다는 사실을 모르기 때문입니다."

- 실시간 비일관성 맵에서 위반 셀 점멸
- 사슬 꺾은선에서 단조성이 깨진 구간 강조
- **차익 전략 표 제시** — 비용 0.97, 최소 수익 1.00

### Act 2 — 규모 (30초, 슬라이드 + 화면 4)

> "2025년 논문이 Polymarket 입찰 **8,600만 건**을 분석했습니다. 찾아낸 논리 의존 시장 쌍은 **13개**였습니다.
> 관계를 기술한 지식 체계가 없었기 때문입니다.
> **저희는 6주간 N건을 자동 탐지했습니다.**"

- 판정 분포: EXECUTABLE / ILLIQUID / UNPROFITABLE
- 정직하게: *"대부분은 실제로 못 먹습니다. 논문의 62% 실패율이 저희 데이터에서도 재현됐습니다."*

### Act 3 — 해법: CoherentAMM (70초, 화면 3) ★★ **핵심**

> "그럼 고칠 수 있을까요? **검사로는 안 됩니다.** 외부 충격이 오면 또 깨집니다.
> 저희는 **애초에 모순이 표현될 수 없는 시장**을 만들었습니다."

- 상태공간 설명 (ω₁…ω₅), 상태 확률 막대 합계 = 1.000
- 이진 시장 4개 가격이 **항상 단조 감소**함을 보여줌
- **[위반 시도] 버튼 클릭** — "우승 가격을 진출보다 높여보겠습니다"
- 대량 매수를 넣어도 **두 가격이 함께 올라가며 순서가 유지됨**
- 화면 표시: `p(우승) ≤ p(진출) — 상태공간 구조상 위반 불가`
- 온체인 트랜잭션 해시와 가스 사용량 표시

> "제약을 검사해서 막은 게 아닙니다. **결과공간을 다시 정의해서, 모순이 애초에 존재할 수 없게** 만들었습니다."

### Act 4 — 차별점과 한계 (40초, 슬라이드)

| | negRisk (Polymarket) | CoherentAMM |
|---|---|---|
| 축 | 팀 간 배타 | **라운드 간 중첩** |
| 범위 | 사전 정의 그룹 내 | **별개 이벤트 간** |

> "Polymarket의 negRisk는 '누가 이기나'를 다룹니다. 저희는 '어디까지 가나'를 다룹니다. **축이 직교합니다.**
>
> 한계도 말씀드리면, 두 축을 동시에 다루면 조합 폭발이 일어나 **#P-hard**가 됩니다. 저희는 사슬 구조로 제한해 **O(n)** 을 유지했습니다."

### 기술 증명 대응표

| 장면 | 증명 | 축 |
|---|---|---|
| Act 1 | 실시간 스트림 처리, 관계 그래프 | 빅데이터 + 그래프 |
| Act 2 | 대규모 백테스트, 정량 분석 | 빅데이터 |
| **Act 3** | **온체인 LMSR, 순서형 상태공간** | **블록체인 (메인)** |
| Act 4 | 이론적 이해도 | 전체 |

---

## 18. 범위 밖 (YAGNI)

| 제외 항목 | 이유 |
|---|---|
| **실거래 / 실자금 투입** | **절대 금지.** 페이퍼 트레이딩만 |
| 팀 축 × 라운드 축 결합 | 조합 폭발, #P-hard |
| 탈중앙 오라클 (Chainlink/UMA) | 관리자 정산으로 대체. 주제가 아님 |
| 토큰 이코노미 / 거버넌스 | 본질과 무관 |
| 임의 논리식 지원 | MUTEX·IMPLIES 2종으로 제한 |
| 컨트랙트 업그레이드 패턴 | 불변성이 취지 |
| MetaMask 지갑 연동 | 백엔드 관리 지갑으로 데모 |
| 정치·경제 시장 확장 | 스포츠 1~2개 리그로 한정 |
| 모바일 대응 | 데스크톱 데모 |

---

## 부록 A — W1 착수 체크리스트

- [ ] `py-clob-client` 설치, Gamma API로 활성 시장 전량 덤프
- [ ] **중첩 시장 실재 확인** — 같은 팀의 라운드별 시장이 별도로 존재하는가 (R1)
- [ ] negRisk 그룹 목록 확보 (정답 라벨용)
- [ ] 오더북 스냅샷 수집 파일럿 (레이트리밋 확인)
- [ ] **과거 가격에서 비일관 사례 소급 탐색** — 1건이라도 발견 (게이트)
- [ ] LMSR 오프체인 프로토타입 (Python) — 수식 검증
- [ ] PRBMath 설치 및 `exp`/`ln` 가스 실측
- [ ] Docker Compose 골격 기동, 메모리 실측
- [ ] 대상 리그 확정 (MLB 포스트시즌 권장)

## 부록 B — 미결정 사항

| 항목 | 결정 시점 |
|---|---|
| 대상 리그·종목 | W1 |
| 상태 수 n (라운드 개수) | W1 |
| 유동성 파라미터 b | W2 |
| ε 임계값 (초기 0.005) | W3 |
| 오더북 스냅샷 주기 | W1 (레이트리밋 확인 후) |
| Polygon Amoy 배포 여부 | W4 |
| 프로젝트 정식 명칭 | W2 |

## 부록 C — 참고문헌

1. **Unravelling the Probabilistic Forest: Arbitrage in Prediction Markets** — [arXiv:2508.03474](https://arxiv.org/abs/2508.03474) / AFT 2025
2. **Semantic Trading: Agentic AI for Clustering and Relationship Discovery in Prediction Markets** — [arXiv:2512.02436](https://arxiv.org/pdf/2512.02436)
3. **ParlayMarket: AMM for Parlay-Style Joint Contracts** — [arXiv:2603.22596](https://arxiv.org/html/2603.22596)
4. **Designing Automated Market Makers for Combinatorial Securities** — [arXiv:2411.08972](https://arxiv.org/pdf/2411.08972)
5. **Complexity of Combinatorial Market Makers** — Chen & Pennock, ACM EC 2008 ([DOI](https://dl.acm.org/doi/10.1145/1386790.1386822))
6. **Combinatorial Arbitrage: Why 62% of LLM-Detected Dependencies Fail** — [Substack](https://navnoorbawa.substack.com/p/combinatorial-arbitrage-in-prediction)
7. **Polymarket negRisk foundations** — [Autonomous Finance](https://www.autonomous.finance/research/en-US/polymarket-negrisk-foundations)
8. [`Polymarket/py-clob-client`](https://github.com/Polymarket/py-clob-client) — 공식 Python 클라이언트
9. [Polymarket Docs — Get order book](https://docs.polymarket.com/api-reference/market-data/get-order-book)
10. **PRBMath** — [github.com/PaulRBerg/prb-math](https://github.com/PaulRBerg/prb-math)
11. **How Prediction Markets Scaled to USD 21B Monthly Volume in 2026** — [TRM Labs](https://www.trmlabs.com/resources/blog/how-prediction-markets-scaled-to-usd-21b-in-monthly-volume-in-2026)
12. **Prediction Markets Hit $24B a Month** — [Forbes, 2026-07-01](https://www.forbes.com/sites/nathangoldman/2026/07/01/prediction-markets-hit-24b-a-month-now-states-are-fighting-back/)
