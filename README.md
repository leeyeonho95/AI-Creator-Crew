<div align="center">

<img src="./docs/img/페이지/랜딩1.png" alt="아크크" width="820" />

# 아크크 · AICC

### AI Creator Crew — AI 창작물 블라인드 쌍대비교 투표 서비스

**인지도가 아니라 작품으로 줄 세운다. 그리고 그 집계를 아무도 못 고치게 한다.**

[![운영](https://img.shields.io/badge/운영-j15a302.p.ssafy.io-2f6f4e?style=for-the-badge)](https://j15a302.p.ssafy.io/)
[![개발](https://img.shields.io/badge/개발-/dev-6c8ebf?style=for-the-badge)](https://j15a302.p.ssafy.io/dev/)
[![문서](https://img.shields.io/badge/문서-docs-d79b00?style=for-the-badge)](./docs/README.md)

SSAFY 15기 특화 프로젝트 · **S15P21A302**

</div>

---

## 무엇을 푸는가

AI 이미지 생성이 흔해지면서 **"잘 만든 것"을 가릴 기준이 사라졌다.**

기존 창작 커뮤니티는 좋아요와 조회수로 작품을 줄 세운다. 그런데 이 수치는 작품의 질이 아니라
**작가의 인지도**를 잰다. 팔로워가 많으면 평범한 작품도 상위에 오르고, 처음 올린 사람은
아무리 잘 만들어도 묻힌다. 누구나 몇 초 만에 결과물을 뽑는 AI 창작에서는 이 문제가 더 심하다.

아크크는 세 가지로 이 문제를 푼다.

| | |
| --- | --- |
| **블라인드** | 평가할 때 작가·점수·태그를 감춘다. 작품만 보고 고른다 |
| **쌍대비교** | "10점 만점에 몇 점"이 아니라 **"둘 중 어느 쪽"** 만 묻는다 |
| **검증 가능성** | 집계 결과를 블록체인에 봉인해 **운영자도 못 고치게** 한다 |

앞의 둘은 평가의 공정성을, 세 번째는 그 공정성을 **증명**하는 문제를 푼다.

---

## 핵심 화면

### 블라인드 쌍대비교 — 이 화면이 서비스의 존재 이유다

<img src="./docs/img/페이지/투표4.png" alt="블라인드 투표" width="820" />

두 장이 나란히 뜨고 **작가도, 점수도, 제목도 보이지 않는다.** 네비게이션까지 감춰
고르는 일만 남긴다. 좌우 배치는 매번 무작위다.

> **블라인드는 서버에서 막는다.** 프론트가 안 그리는 게 아니라 API 응답에 **아예 담기지 않는다.**
> 화면 코드로만 막으면 개발자 도구로 볼 수 있다.

쌍대비교 결과는 **Elo 레이팅**으로 환산된다. 절대 평점은 사람마다 기준이 달라 비교가 안 되지만,
"이 둘 중 어느 쪽"은 기준을 말로 정의할 필요가 없다.

### AI 스튜디오 — 만들고, 올리고, 평가받는다

<img src="./docs/img/페이지/스튜디오1.png" alt="스튜디오" width="820" />

프롬프트를 쓰면 GPU 서버가 그린다. 한국어 의도를 영어 프롬프트로 조립하는 **AI 코칭**이 붙는다.
모델은 4종이고 단가가 다르다.

> **토큰 차감이 생성 뒤에 온다.** 순서가 거꾸로처럼 보이지만 의도한 설계다.
> 먼저 태우면 생성이 실패했을 때 돌려줄 방법이 없다 — 컨트랙트에 환불용 역발행이 없다.
> 대신 **홀드**를 먼저 잡는다. 홀드는 DB 에만 있고 체인에는 없어서, 실패하면 풀면 끝이다.

### 그 밖의 화면

| | | |
| --- | --- | --- |
| <img src="./docs/img/페이지/갤러리.png" width="260" /> | <img src="./docs/img/페이지/랭킹.png" width="260" /> | <img src="./docs/img/페이지/멘토.png" width="260" /> |
| **갤러리** — 격자에는 작가·점수가 없다 | **랭킹** — 월별이 기본, 누적은 따로 | **멘토링** — 토큰 에스크로 기반 |
| <img src="./docs/img/페이지/내그림.png" width="260" /> | <img src="./docs/img/페이지/토큰.png" width="260" /> | <img src="./docs/img/페이지/관리자2.png" width="260" /> |
| **내 작품** — 패배 분석 리포트로 이어진다 | **토큰 내역** — 잔액은 체인 값 | **관리자** — 검수·제재만. 점수는 못 건드린다 |

화면 33개 전체는 **[화면 정의서](./docs/09_화면_정의서.md)** 에 있다.

---

## 왜 블록체인인가

**이 프로젝트에서 블록체인이 실제로 하는 일은 하나다 — 집계 결과를 나중에 못 고치게 만드는 것.**

평가 서비스의 가장 큰 불신은 "운영자가 순위를 조작했을 수도 있다" 이다.
DB 는 관리자가 언제든 `UPDATE` 할 수 있고, 그랬는지 알 방법이 없다.

시즌이 끝나면 그 구간 **전체 경기 로그의 머클루트**와 **Elo 계산 규칙의 해시**를
컨트랙트에 한 번 봉인한다. 봉인된 시즌은 `ADMIN_ROLE` 로도 고칠 수 없다.

```solidity
require(sealedAt == 0);   // AlreadySealed
```

`/verify` 화면은 **우리 서버를 거치지 않는다.** 브라우저가 공개 RPC 로 컨트랙트를 직접 읽고,
경기 로그를 내려받아 머클루트를 재계산해 대조한다. **우리를 믿지 않아도 확인할 수 있다.**

| 온체인에 올린다 | 올리지 않는다 |
| --- | --- |
| 시즌 머클루트 · Elo 해시 · 순위 해시 | 개별 투표 |
| 작품 파일 해시 | **이미지 원본** |
| 토큰 발행·소각·이전 | 분석 결과 · 품질 점수 |

**투표 80,409건이 쌓여도 봉인은 시즌당 1건이다.** 건별로 올리면 비용도 문제지만,
투표가 느려지면 아무도 안 한다.

### 컨트랙트 5종

| 컨트랙트 | 역할 |
| --- | --- |
| `CrewToken` (ERC-20) | 활동 보상 · 생성 결제. **현금으로 살 수 없다** — 판매 함수가 아예 없다 |
| `SeasonRegistry` | 시즌 머클루트 · Elo 파라미터 해시 봉인 |
| `WorkRegistry` | 작품 지문 기록 · 재등록 차단 |
| `MentoringEscrow` | 멘토링 예치 · 지급 · **72시간 자동 반환** |
| `PaidUnlock` | 프롬프트 열람권 구매 (전액 창작자 지급) |

> **개인키는 서버에 없다.** 사용자 트랜잭션은 브라우저의 MetaMask 가 서명하고 서버는 검증만 한다.
> 서버 지갑은 정산용 하나이고 `chain-listener` 에만 있다.
> 쓰는 쪽은 사용자가 서명하고, 버는 쪽(보상)은 오라클이 대신 호출한다.

---

## 시스템 구성

**2026-09-26~27 에 모놀리스에서 MSA 로 전환했다.** dev·prod 둘 다 무손실 전환을 마쳤다.

<img src="./docs/img/%EC%8B%9C%EC%8A%A4%ED%85%9C%EC%95%84%ED%82%A4%ED%85%8D%EC%B2%98%20%EC%B5%9C%EC%A2%85.png" alt="시스템 아키텍처" width="900" />

| 계층 | 구성 |
| --- | --- |
| 업무 서비스 | `identity` 8081 · `artwork` 8082 · `evaluation` 8083 · `studio` 8085 · `mentoring` 8086 |
| 화면 조립 | `backend(app)` 8080 — 여러 서비스를 불러 한 응답으로 합친다 |
| 체인 | `blockchain-service` 8084 (전용 DB) ↔ `chain-listener` (서버 지갑 보유) |
| AI | FastAPI 3종 — 태그·스타일 분류 · 이미지 생성 · 프롬프트 가이드 |
| 데이터 | PostgreSQL 17 · Redis · MinIO |
| 입구 | 호스트 nginx `:443` → Gateway(nginx) → 각 서비스 |

> 위 그림은 **논리 구성**이다. DB 가 서비스마다 따로 그려져 있지만 실제로는 PostgreSQL 한
> 인스턴스 안에 **schema 5개 + `public`** 으로 나뉘고, `blockchain` 만 별도 인스턴스다.
> 서비스마다 자기 schema 에만 붙는 **제한 계정**을 쓴다.

Gateway·RabbitMQ 큐·GPU 서버까지 포함한 상세 다이어그램은
**[`06_Infra/architecture.md`](./06_Infra/architecture.md)** (Mermaid 6종)
또는 [draw.io 판](./06_Infra/architecture.drawio) 에 있다.

### 아키텍처 불변 규칙

이 다섯 가지는 설계 결정이다. 어길 만한 코드를 발견하면 작성하지 말고 먼저 물어본다.

1. **DB 에 쓰는 주체는 Spring 하나다.** Node·FastAPI 는 PostgreSQL 에 직접 붙지 않는다
2. **개인키는 서버에 없다.** 사용자 트랜잭션은 MetaMask 가 서명한다
3. **체인 이벤트 처리는 멱등해야 한다.** `tx_hash + log_index` 가 유니크 키다
4. **외부에 열린 포트는 22 / 80 / 443 뿐이다**
5. **온체인에 올리는 것은 최소한이다**

---

## 기술 스택

| 구분 | 스택 |
| --- | --- |
| **Frontend** | React 19.2 · TypeScript 6.0 · Vite 8.2 · Tailwind 4.3 · TanStack Query · **viem** · zod |
| **Backend** | Java 21 (Temurin) · Spring Boot 4.1.1 · 내장 Tomcat 11 · Gradle 9.7.1 · Hibernate 7.4 · Flyway |
| **AI** | Python 3.11 · FastAPI · CLIP · SDXL · Juggernaut XL · Ollama (qwen2.5:7b) |
| **Blockchain** | Solidity 0.8.24 · Hardhat 2.22 · OpenZeppelin 5.1 · ethers 6.13 |
| **Data** | PostgreSQL 17 · Redis 8 · MinIO · RabbitMQ 3.13 |
| **Infra** | Ubuntu 24.04 · Docker 29.7 · nginx · Jenkins · Let's Encrypt |

---

## 디렉터리

| 경로 | 내용 | 언어 |
| --- | --- | --- |
| [`01_Frontend/`](./01_Frontend/README.md) | React 19 + TypeScript + Vite. 체인 접근은 **viem** | TS |
| [`02_Backend/`](./02_Backend/README.md) | Spring Boot. 업무 서비스 6 + Gateway + 화면 조립 | Java 21 |
| [`03_Chain/`](./03_Chain/README.md) | `contracts/` Hardhat · `listener/` 이벤트 수신 | Solidity · Node |
| [`05_ML/`](./05_ML/README.md) | FastAPI. 이미지 생성·검증·태깅·코칭 | Python |
| [`06_Infra/`](./06_Infra/README.md) | Compose · nginx · Jenkins · 배포 스크립트 | — |
| [`docs/`](./docs/README.md) | **프로젝트 문서** | — |
| [`exec/`](./exec/README.md) | **제출물** (빌드·외부서비스·시연·DB) | — |

---

## 문서

| 문서 | 내용 |
| --- | --- |
| [요구사항 명세서](./docs/01_요구사항_명세서.md) | 배경 · 목표 · 비기능 요구사항 · 제약 |
| [기능 명세서](./docs/02_기능_명세서.md) | 기능 **117개** 와 구현 현황 |
| [API 명세서](./docs/03_API_명세서.md) | endpoint **106개** |
| [시스템 아키텍처](./docs/04_시스템_아키텍처.md) | MSA 구성 · 통신 · 불변 규칙 |
| [데이터베이스 설계](./docs/05_데이터베이스_설계.md) | schema 6 · 표 39 · 계정 권한 |
| [블록체인 설계](./docs/06_블록체인_설계.md) | 컨트랙트 5종 · 신뢰 구조 |
| [AI 파이프라인](./docs/07_AI_파이프라인.md) | 생성 · 분석 · 코칭 경로 |
| [인프라 및 배포](./docs/08_인프라_및_배포.md) | CI/CD · MSA 전환 · 운영 기록 |
| [화면 정의서](./docs/09_화면_정의서.md) | 화면 **33개** 와 캡처 |
| [트러블슈팅](./docs/10_트러블슈팅.md) | 실제로 터진 일 **15건** |

**전체 색인 → [`docs/README.md`](./docs/README.md)**

---

## 빠른 시작

```bash
git clone https://lab.ssafy.com/s15-blockchain-pred-sub1/S15P21A302.git
cd S15P21A302

# 백엔드 — Gradle Wrapper 포함. 별도 설치 불필요
cd 02_Backend && ./gradlew build

# 프론트엔드
cd 01_Frontend && npm ci && npm run dev

# 컨트랙트 — 로컬 인메모리 EVM. 개인키·가스 불필요
cd 03_Chain/contracts && npm ci && npm test

# AI 서버
cd 05_ML && pip install -r requirements.txt && pytest
```

배포는 **[`exec/01_빌드_및_배포_가이드.md`](./exec/01_빌드_및_배포_가이드.md)** 를 본다.

> **인프라는 맨손 `docker compose` 를 쓰지 않는다.** `-p` 를 빠뜨리면 볼륨이 새로 생긴다.
> ```bash
> bash 06_Infra/scripts/deploy.sh --env dev --base
> bash 06_Infra/scripts/health-check.sh --env dev --retries 40
> ```

---

## 규모

| | |
| --- | --- |
| 기능 | **117개** (P0 54 · P1 38 · P2 21 · P3 4) |
| 공개 API | **106개** |
| 화면 | **33개** |
| DB 표 | **39개** (schema 6개) |
| 스마트 컨트랙트 | **5종** |
| 누적 투표 | **80,409건** |
| 등록 작품 | **650개** |

---
---

# 협업 수칙

> 아래는 팀 협업 규칙이다. 개발 기간 동안 쓰던 내용을 그대로 둔다.

## ☀️ Morning Routine
```
git fetch
git switch dev
git pull origin dev
git switch [본인 작업 브랜치]
git merge dev

# 충돌 발생 시:
#   1. 충돌 파일 수정
#   2. git add <파일>
#   3. git commit
```

## Commit Convention
| Type | 설명 |
| --- | --- |
| `✨ Feat` | `새로운 기능 추가` |
| `🐛 Fix` | `버그 수정` |
| `📝 Docs` | `문서 수정` |
| `⚡️ Style` | `코드 포맷팅, 세미콜론 수정, 코드 변경 없음` |
| `♻️ Refactor` | `코드 리팩토링` |
| `🧪 Test` | `테스트 코드 추가/수정` |
| `🏗️ Chore` | `빌드, 패키지, 설정 등 기타 변경` |
| `🎨 Design` | `UI, CSS 변경` |
| `💡 Comment` | `주석 추가 및 수정` |
| `✅ Init` | `프로젝트 초기 생성` |
| `🚚 Rename` | `파일 또는 폴더 이름 변경` |
| `🔥 Remove` | `파일 삭제` |

#### Tip
[![Gitmoji](https://img.shields.io/badge/gitmoji-%20😜%20😍-FFDD67.svg?style=for-the-badge)](https://gitmoji.dev/) 설치 가이드
```
1. node js 설치
2. node -v / npm -v 로 버전 확인
3. npm i -g gitmoji-cli 로 깃모지 설치
4. gitmoji -c 로 깃모지 활용 (커밋메시지 편하게 남기기)
```

## Branch Guide
  ![gitflow](./docs/img/gitflow_img.png)
```
master Branch (Main Release Branch)
  ↑
  ├─ Merge(Pull) Request (Tested & Ready)
  │
dev Branch(Development Integration Branch)
  ↑
  ├─ Merge(Pull) Request
  │
Feature Branches - Role-based
  ├─ feat/FE/Web_Dashboard
  ├─ feat/BE/DB_ERD
  ├─ feat/AI/Model_Training
  ├─ feat/Infra/Docker_Setup
  └─ feat/Docs/README
  ```

## Branch Control
```
온라인 git 현황 최신화
git fetch

현재 "로컬" 브랜치 확인
git branch

새로운 브랜치 생성
git switch -c [브랜치 명]

브랜치 이동
git switch [이동 할 브랜치 명]

작업 현황 임시 저장
git stash

임시 저장 내역 불러오기
git stash pop

변경사항 저장
git add . (점 하나면 변경한 작업물 모두)

커밋 메시지 남기기
git commit -m "[커밋 메시지 제목]" -m "[커밋 메시지 본문]"
or
git commit (편집기에서 작성)
or
gitmoji -c

원격 저장소에 변경사항 업로드
git push origin [브랜치 명]
```
---
### 협업 툴
[![Notion](https://img.shields.io/badge/Notion-000000?style=for-the-badge&logo=notion&logoColor=white)](
https://app.notion.com/p/PJT-3c0549cc9a0d8079a4cae7cb0151d6de?source=copy_link)
[![Jira](https://img.shields.io/badge/Jira-0052CC?style=for-the-badge&logo=jira&logoColor=white)](https://ssafy.atlassian.net/jira/software/c/projects/S15P21A302/summary)
