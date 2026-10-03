<div align="center">

<img src="./docs/readme/img/landing.webp" alt="아크크 AI Creator Crew" width="860" />

# 🎨 아크크 · AI Creator Crew

**AI로 만든 그림을 걸고, 같은 스타일끼리 1대1로 겨루고, 검증된 멘토에게 배우는 곳**

[![Service](https://img.shields.io/badge/Service-j15a302.p.ssafy.io-4f6138?style=for-the-badge)](https://j15a302.p.ssafy.io/)
[![요구사항 정의서](https://img.shields.io/badge/요구사항_정의서-Notion-000000?style=for-the-badge&logo=notion&logoColor=white)](https://app.notion.com/p/3cf549cc9a0d8071b68dec7f44655496)
[![API 명세서](https://img.shields.io/badge/API_명세서-Notion-000000?style=for-the-badge&logo=notion&logoColor=white)](https://app.notion.com/p/API-3dd549cc9a0d805ab469f8c5ce57c6b4)

SSAFY 15기 특화 프로젝트 (블록체인) · **2026.08.25 ~ 2026.09.28 (5주)** · 6인 팀

</div>

> **인지도가 아니라 작품으로 줄 세우고, 그 집계를 아무도 못 고치게 한다.**
> 작가를 가린 1대1 비교 투표로 순위를 매기고, 시즌 결과는 블록체인에 봉인해 운영자도 바꿀 수 없게 했습니다.

<br />

## 📑 목차

1. [프로젝트 개요](#-프로젝트-개요)
2. [주요 기능](#-주요-기능)
3. [서비스 화면](#-서비스-화면)
4. [시스템 아키텍처](#-시스템-아키텍처)
5. [핵심 기술](#-핵심-기술)
6. [나의 기여 — 블록체인 파트](#-나의-기여--블록체인-파트)
7. [트러블슈팅](#-트러블슈팅)
8. [기술 스택](#-기술-스택)
9. [문서 · 산출물](#-문서--산출물)
10. [디렉터리 구조](#-디렉터리-구조)
11. [개발 가이드](#-개발-가이드)
12. [팀](#-팀)

<br />

## 🎯 프로젝트 개요

### 문제

생성형 AI로 누구나 그림을 만들 수 있게 됐지만, **결과물이 어느 수준인지 알려 주는 곳이 없습니다.**

- **객관적인 평가가 없다** — 좋아요는 작품이 아니라 작가의 팔로워 수를 따라갑니다.
- **물어볼 사람이 없다** — 프롬프트 강의는 많지만, 내 그림을 보고 고칠 점을 짚어 주는 사람은 드뭅니다.
- **평가를 믿기 어렵다** — 운영자가 DB 의 순위를 고쳐도 사용자는 알 방법이 없습니다.

### 해결

| | 방법 |
| --- | --- |
| **블라인드** | 투표 화면에서 작가·점수·제목을 가립니다. API 응답에서부터 빼서 개발자 도구로도 볼 수 없습니다 |
| **쌍대비교 + Elo** | "몇 점?"이 아니라 "둘 중 어느 쪽?"만 묻고, 결과를 스타일별 Elo 레이팅으로 환산합니다 |
| **검증 가능성** | 시즌이 끝나면 경기 로그의 머클 루트를 체인에 봉인합니다. 누구나 서버 없이 다시 계산해 대조할 수 있습니다 |
| **배움** | 순위로 검증된 멘토에게 질문하고, AI 코칭으로 프롬프트를 고쳐 다시 겨룹니다 |

### 규모

| 기능 | 공개 API | 화면 | DB 표 | 스마트 컨트랙트 | 누적 투표 | 등록 작품 |
| :-: | :-: | :-: | :-: | :-: | :-: | :-: |
| **117개** | **106개** | **33개** | **39개** | **5종** | **80,409건** | **650개** |

<sub>2026-09-28 기준. 9월 말 SSAFY 교육생 대상으로 실사용 공개했습니다.</sub>

<br />

## ✨ 주요 기능

### 1. 갤러리 — 작품만 보이는 전시관

<img src="./docs/readme/gif/gallery.gif" width="720" />

사실적 · 일러스트 · 애니메이션 · 3D 렌더 · 수채/회화 · 미니멀 그래픽 · 픽셀 아트, **7개 스타일**로 자동 분류된 작품을 둘러봅니다. 격자에는 작가와 점수가 보이지 않습니다.

### 2. 블라인드 1:1 투표

<img src="./docs/readme/gif/vote.gif" width="720" />

스타일을 고르면 같은 스타일의 작품 두 장이 이름 없이 나란히 뜹니다. 좌우 배치는 매번 무작위이고, 고른 결과는 Elo 레이팅에 반영됩니다.

<img src="./docs/readme/gif/vote-token.gif" width="720" />

한 세션(10쌍)을 마치면 내가 고른 작품을 모아 보여 주고, **CREW 토큰 보상**이 지급됩니다.

### 3. 스타일별 랭킹

<img src="./docs/readme/gif/ranking.gif" width="720" />

스타일마다 월간·누적 순위표가 따로 있습니다. 상위 작품은 시상대에, 나머지는 레이팅·경기 수·승률과 함께 목록에 오릅니다.

### 4. 게임 — 대중의 픽 · 프롬프트 맞히기

| 대중의 픽 | 프롬프트 맞히기 |
| :-: | :-: |
| <img src="./docs/readme/gif/game-popular.gif" width="400" /> | <img src="./docs/readme/gif/game-prompt.gif" width="400" /> |
| 두 작품 중 사람들이 더 많이 고른 쪽을 맞힙니다 | 프롬프트를 보고 그 결과물을 고릅니다 |

### 5. AI 스튜디오

<img src="./docs/readme/gif/studio.gif" width="720" />

모델과 비율을 고르고 프롬프트를 쓰면 GPU 서버가 그립니다. 한국어로 말한 의도를 영어 프롬프트로 조립해 주는 **AI 가이드**가 붙어 있습니다.

### 6. 작품 업로드

<img src="./docs/readme/gif/upload.gif" width="720" />

다른 생성형 AI 로 만든 그림도 올릴 수 있습니다. 업로드하면 스타일과 태그가 자동으로 분류되고, 작품 파일의 해시가 체인에 기록돼 같은 작품을 다시 등록할 수 없습니다.

### 7. 검증된 멘토링

| 멘토 찾기 | 멘토 상세 |
| :-: | :-: |
| <img src="./docs/readme/img/mentor-list.webp" width="400" /> | <img src="./docs/readme/img/mentor-detail.webp" width="400" /> |

멘토 자격은 신청이 아니라 **성적**으로 얻습니다. 질문 비용은 컨트랙트가 맡아 두었다가, 답변하면 멘토에게 지급하고 72시간 안에 답이 없으면 질문자에게 돌려줍니다.

<br />

## 🖼 서비스 화면

| | | |
| :-: | :-: | :-: |
| <img src="./docs/readme/img/intro.webp" width="270" /> | <img src="./docs/readme/img/vote-style.webp" width="270" /> | <img src="./docs/readme/img/vote-pair.webp" width="270" /> |
| 소개 | 투표 — 스타일 선택 | 투표 — 1:1 비교 |
| <img src="./docs/readme/img/vote-picks.webp" width="270" /> | <img src="./docs/readme/img/ranking-podium.webp" width="270" /> | <img src="./docs/readme/img/ranking-list.webp" width="270" /> |
| 투표 — 내가 고른 것들 | 랭킹 — 시상대 | 랭킹 — 순위표 |
| <img src="./docs/readme/img/game-popular-play.webp" width="270" /> | <img src="./docs/readme/img/game-prompt-play.webp" width="270" /> | <img src="./docs/readme/img/studio.webp" width="270" /> |
| 게임 — 대중의 픽 | 게임 — 프롬프트 맞히기 | AI 스튜디오 |

화면 33개 전체는 [화면 정의서](./docs/09_화면_정의서.md)에 있습니다.

<br />

## 🏗 시스템 아키텍처

<img src="./docs/readme/img/architecture.webp" alt="시스템 아키텍처" width="900" />

| 계층 | 구성 |
| --- | --- |
| 프론트엔드 | React 19 + TypeScript. 체인 조회는 viem, 서명은 MetaMask |
| 업무 서비스 | Spring Boot MSA — `identity` · `artwork` · `evaluation` · `studio` · `mentoring` + 화면 조립 `app` |
| 체인 | `blockchain-service` (Spring, 전용 DB) ↔ `chain-listener` (Node.js, 정산용 지갑 보유) ↔ 컨트랙트 5종 |
| AI | FastAPI 3종 — 태그·스타일 분류 · 이미지 생성 · 프롬프트 가이드 |
| 데이터 | PostgreSQL 17 (서비스별 schema) · Redis · MinIO |

### AI 생성 파이프라인

<img src="./docs/readme/img/ai-pipeline.webp" alt="AI 파이프라인" width="900" />

생성·코칭 요청은 RabbitMQ 큐를 거쳐 GPU 서버의 워커가 처리합니다. 태깅은 EC2 의 ML 컨테이너(CLIP, qwen2.5-vl)에서, 생성은 SDXL 계열 모델과 외부 이미지 API 에서 처리합니다.

<br />

## 🔑 핵심 기술

### 1. 시즌 봉인과 서버 없는 검증

**블록체인이 하는 일은 하나입니다 — 집계 결과를 나중에 못 고치게 만드는 것.**

1. 한 달이 끝나면 스타일별 **경기 로그 전체의 머클 루트**, Elo 규칙 해시, 순위 해시를 계산합니다.
2. 세 값을 `SeasonRegistry` 에 **한 번만** 봉인합니다. 봉인된 시즌은 `ADMIN_ROLE` 로도 고칠 수 없습니다.
3. `/verify` 화면과 검증 CLI 는 **팀 서버를 거치지 않고** 공개 RPC 로 봉인값을 읽은 뒤, 경기 로그로 다시 계산해 대조합니다.

| 온체인에 올린다 | 올리지 않는다 |
| --- | --- |
| 시즌 머클 루트 · Elo 규칙 해시 · 순위 해시 | 개별 투표 |
| 작품 파일 해시 | 이미지 원본 |
| 토큰 발행 · 소각 · 이전 | 분석 결과 · 품질 점수 |

투표 8만 건이 쌓여도 봉인은 시즌당 1건입니다. 건별로 올리면 투표가 느려집니다.

### 2. 토큰 경제와 컨트랙트 5종

| 컨트랙트 | 역할 |
| --- | --- |
| `CrewToken` (ERC-20) | 활동 보상 · 생성 결제. 판매 함수가 없어 현금으로 살 수 없습니다 |
| `SeasonRegistry` | 시즌 머클 루트 · Elo 규칙 해시 봉인 |
| `WorkRegistry` | 작품 지문 기록 · 재등록 차단 |
| `MentoringEscrow` | 멘토링 예치 · 지급 · 72시간 자동 반환 |
| `PaidUnlock` | 프롬프트 열람권 구매 |

**개인키는 사용자에게 있습니다.** 쓰는 트랜잭션은 브라우저의 MetaMask 가 서명하고, 보상처럼 서버가 대신 호출하는 일은 운영 권한만 가진 릴레이어 지갑이 맡습니다. 네트워크는 가스비가 0 인 SSAFY 체인(Hyperledger Besu)입니다.

### 3. 생성 결제는 "홀드 → 생성 → 차감"

토큰을 먼저 소각하면 생성이 실패했을 때 돌려줄 방법이 없습니다. 그래서 DB 에만 있는 **홀드**를 먼저 잡고, 생성이 성공한 뒤에 체인에서 차감합니다. 실패하면 홀드만 풀면 됩니다.

### 4. 무손실 MSA 전환

2026-09-26~27 에 모놀리스를 업무 서비스 5개 + 화면 조립 서비스로 나눴습니다. 서비스마다 자기 schema 에만 접근하는 제한 계정을 쓰고, dev·prod 모두 데이터 손실 없이 전환했습니다.

<br />

## 🙋 나의 기여 — 블록체인 파트

> **이연호** · 백엔드(블록체인) · 커밋 129건, `03_Chain` 디렉터리 커밋 85건(팀 내 최다)
> 블록체인 파트는 2인이 나눠 맡았습니다. 아래는 제가 직접 만든 부분입니다.

| 영역 | 작업 |
| --- | --- |
| 컨트랙트 | **MentoringEscrow** 설계·구현·배포 — 상태 가드와 CEI 순서로 이중 지급 차단, 72시간 후 누구나 반환 가능, 테스트 39건 |
| 검증 CLI | 공개 RPC 와 경기 로그만으로 봉인값 5종을 재계산·대조하는 `verify` · `prove` · `check` · `badges`, 테스트 61건, Jenkins CI 편입 |
| 계산 규약 | 이중 해싱 머클 트리, 정수 기반 Elo 를 골든 벡터로 고정 — 세 구현이 40건 모두 일치 |
| 체인 연동 서버 | `chain-listener` 스캐폴딩 · 설정 검증 · 멘토링 지급 엔드포인트, Sepolia → SSAFY 체인 이전 |
| 운영 · 보안 | 서버 키와 admin 분리(릴레이어 지갑), 권한 부여·회수 스크립트, 실사용 공개 전 배포자 운영 권한 4종 회수 |
| 문서 | 블록체인 기술 스펙 정본(약 2,000줄), 백엔드·프론트 연동 요청서, 시연 증거 |

<br />

## 🔥 트러블슈팅

<details>
<summary><b>시즌 목록 조회 35.5초 → 0.36초</b> (약 100배)</summary>
<br />

- **문제** — 검증 화면이 시즌 목록을 `SeasonSealed` 이벤트로 읽게 바꾸자 조회에 35,562 ms 가 걸렸습니다.
- **원인** — 로그 수가 아니라 스캔 범위 문제였습니다. 인덱스 필터를 걸어도 35,070 ms 로 같았고, 시작 블록을 짐작으로 넣으면 앞쪽 시즌이 에러 없이 빠졌습니다.
- **해결** — 배포 트랜잭션 영수증에서 컨트랙트 5종의 배포 블록을 실측해 조회 시작점으로 썼습니다.
- **결과** — 35,562 ms → 362 ms. 백엔드에 요청하려던 API 3건이 필요 없어졌습니다.

</details>

<details>
<summary><b>배포자 키 하나가 모든 권한을 쥔 구조</b> → 키 분리와 권한 회수</summary>
<br />

- **문제** — 배포자 지갑 하나가 admin · 봉인 · 토큰 발행 · 지급 권한을 모두 갖고 있었고, 이 키를 서버에 올려야 했습니다.
- **원인** — 서버 키가 유출되면 권한을 회수할 admin 경로까지 같이 뚫려 되돌릴 방법이 없습니다.
- **해결** — 서버에는 운영 권한만 가진 릴레이어 키를 두고 admin 을 분리했습니다. 회수 스크립트는 dry-run 이 기본이고, 남는 쪽의 권한을 `hasRole` 로 먼저 확인해 스스로 잠그는 사고를 막습니다.
- **결과** — 실사용 공개 전(2026-09-22) 배포자 운영 권한 4종을 회수하고, 릴레이어 통과 · 배포자 거부를 확인했습니다.

</details>

<details>
<summary><b>실제 화풍 id 는 1~7 이 아니라 1·2·3·4·5·6·9</b></summary>
<br />

- **문제** — 봉인 스크립트가 실제 화풍을 "1~7 범위"로 판별했습니다.
- **원인** — 마이그레이션 이력을 보니 7·8번이 내려가고 픽셀아트가 9번으로 들어와 있었습니다. "7종"은 개수였지 범위가 아니었습니다.
- **해결** — "데모 번호(255)가 아니면 실제"로 판별을 바꾸고, 월 지정 필수 · 끝나지 않은 달 거부 가드를 넣었습니다.
- **결과** — 한 화풍의 시즌이 데모로 잘못 봉인돼 영영 검증할 수 없게 되는 사고를 봉인 전에 막았습니다.

</details>

팀 전체가 겪은 15건은 [트러블슈팅 문서](./docs/10_트러블슈팅.md)에 있습니다.

<br />

## 🛠 기술 스택

**Frontend**

![React](https://img.shields.io/badge/React_19-61DAFB?style=flat-square&logo=react&logoColor=black)
![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat-square&logo=typescript&logoColor=white)
![Vite](https://img.shields.io/badge/Vite-646CFF?style=flat-square&logo=vite&logoColor=white)
![Tailwind CSS](https://img.shields.io/badge/Tailwind_CSS-06B6D4?style=flat-square&logo=tailwindcss&logoColor=white)
![TanStack Query](https://img.shields.io/badge/TanStack_Query-FF4154?style=flat-square&logo=reactquery&logoColor=white)
![viem](https://img.shields.io/badge/viem-1E1E20?style=flat-square)

**Backend**

![Java](https://img.shields.io/badge/Java_21-007396?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot_4-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![Gradle](https://img.shields.io/badge/Gradle-02303A?style=flat-square&logo=gradle&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-CC0200?style=flat-square&logo=flyway&logoColor=white)

**Blockchain**

![Solidity](https://img.shields.io/badge/Solidity_0.8.24-363636?style=flat-square&logo=solidity&logoColor=white)
![Hardhat](https://img.shields.io/badge/Hardhat-FFF100?style=flat-square&logo=hardhat&logoColor=black)
![OpenZeppelin](https://img.shields.io/badge/OpenZeppelin_5-4E5EE4?style=flat-square&logo=openzeppelin&logoColor=white)
![ethers](https://img.shields.io/badge/ethers.js_6-2535A0?style=flat-square&logo=ethereum&logoColor=white)
![Node.js](https://img.shields.io/badge/Node.js-339933?style=flat-square&logo=nodedotjs&logoColor=white)
![Express](https://img.shields.io/badge/Express-000000?style=flat-square&logo=express&logoColor=white)
![Hyperledger Besu](https://img.shields.io/badge/Hyperledger_Besu-2F3134?style=flat-square&logo=hyperledger&logoColor=white)

**AI**

![Python](https://img.shields.io/badge/Python_3.11-3776AB?style=flat-square&logo=python&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-009688?style=flat-square&logo=fastapi&logoColor=white)
![Stable Diffusion](https://img.shields.io/badge/SDXL-8A2BE2?style=flat-square)
![Ollama](https://img.shields.io/badge/Ollama-000000?style=flat-square&logo=ollama&logoColor=white)

**Data · Infra**

![PostgreSQL](https://img.shields.io/badge/PostgreSQL_17-4169E1?style=flat-square&logo=postgresql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-DC382D?style=flat-square&logo=redis&logoColor=white)
![MinIO](https://img.shields.io/badge/MinIO-C72E49?style=flat-square&logo=minio&logoColor=white)
![RabbitMQ](https://img.shields.io/badge/RabbitMQ-FF6600?style=flat-square&logo=rabbitmq&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?style=flat-square&logo=docker&logoColor=white)
![Nginx](https://img.shields.io/badge/Nginx-009639?style=flat-square&logo=nginx&logoColor=white)
![Jenkins](https://img.shields.io/badge/Jenkins-D24939?style=flat-square&logo=jenkins&logoColor=white)

**Collaboration**

[![Notion](https://img.shields.io/badge/Notion-000000?style=flat-square&logo=notion&logoColor=white)](https://app.notion.com/p/PJT-3c0549cc9a0d8079a4cae7cb0151d6de?source=copy_link)
![Jira](https://img.shields.io/badge/Jira-0052CC?style=flat-square&logo=jira&logoColor=white)
![GitLab](https://img.shields.io/badge/GitLab-FC6D26?style=flat-square&logo=gitlab&logoColor=white)

<br />

## 📚 문서 · 산출물

**Notion**

- [요구사항 정의서](https://app.notion.com/p/3cf549cc9a0d8071b68dec7f44655496)
- [API 명세서](https://app.notion.com/p/API-3dd549cc9a0d805ab469f8c5ce57c6b4)

**저장소 문서**

| 문서 | 내용 |
| --- | --- |
| [요구사항 명세서](./docs/01_요구사항_명세서.md) | 배경 · 목표 · 비기능 요구사항 |
| [기능 명세서](./docs/02_기능_명세서.md) | 기능 117개와 구현 현황 |
| [API 명세서](./docs/03_API_명세서.md) | endpoint 106개 |
| [시스템 아키텍처](./docs/04_시스템_아키텍처.md) | MSA 구성 · 통신 · 불변 규칙 |
| [데이터베이스 설계](./docs/05_데이터베이스_설계.md) | schema 6 · 표 39 |
| [블록체인 설계](./docs/06_블록체인_설계.md) | 컨트랙트 5종 · 신뢰 구조 |
| [AI 파이프라인](./docs/07_AI_파이프라인.md) | 생성 · 분석 · 코칭 경로 |
| [인프라 및 배포](./docs/08_인프라_및_배포.md) | CI/CD · MSA 전환 |
| [화면 정의서](./docs/09_화면_정의서.md) | 화면 33개 |
| [트러블슈팅](./docs/10_트러블슈팅.md) | 15건 |
| [블록체인 기술 스펙](./03_Chain/docs/블록체인_기술_스펙.md) | 컨트랙트 · 머클 규칙 · 검증 절차 |

<br />

## 📁 디렉터리 구조

<details>
<summary>펼치기</summary>

```
AI-Creator-Crew
├── 01_Frontend/        # React 19 + TypeScript + Vite
├── 02_Backend/         # Spring Boot MSA
│   ├── services/       #   identity · artwork · evaluation · studio · mentoring · blockchain
│   ├── app/            #   화면 조립 서비스
│   └── shared/         #   공통 모듈
├── 03_Chain/
│   ├── contracts/      # Hardhat — 컨트랙트 5종 · 배포 · 권한 스크립트
│   ├── listener/       # Node.js — 트랜잭션 릴레이 · 이벤트 수신
│   ├── verify/         # 시즌 검증 CLI
│   └── docs/           # 블록체인 기술 스펙 · 연동 요청서 · 시연 증거
├── 05_ML/              # FastAPI — 태깅 · 생성 · 코칭 · GPU 워커
├── 06_Infra/           # Docker Compose · nginx · Jenkins · 배포 스크립트
├── docs/               # 프로젝트 문서
└── exec/               # 빌드 · 배포 가이드
```

</details>

<br />

## 🧭 개발 가이드

<details>
<summary><b>빠른 시작</b></summary>

```bash
git clone https://github.com/leeyeonho95/AI-Creator-Crew.git
cd AI-Creator-Crew

# 백엔드
cd 02_Backend && ./gradlew build

# 프론트엔드
cd 01_Frontend && npm ci && npm run dev

# 컨트랙트 — 로컬 인메모리 EVM, 개인키·가스 불필요
cd 03_Chain/contracts && npm ci && npm test

# 시즌 검증 CLI
cd 03_Chain/verify && npm ci && npm test

# AI 서버
cd 05_ML && pip install -r requirements.txt && pytest
```

배포는 [빌드 및 배포 가이드](./exec/01_빌드_및_배포_가이드.md)를 봅니다.

</details>

<details>
<summary><b>브랜치 전략</b></summary>

```
master   ← 테스트를 마친 릴리스만 MR 로 병합
  └─ dev ← 개발 통합 브랜치
       └─ feat/{FE|BE|AI|Infra|Docs}/{작업명}
```

- feature 브랜치는 `dev` 에서 분기하고, MR 로만 `dev` 에 병합합니다.
- `dev` · `master` 에 직접 push 하지 않습니다.

</details>

<details>
<summary><b>커밋 컨벤션</b></summary>

| Type | 설명 |
| --- | --- |
| `✨ Feat` | 새로운 기능 추가 |
| `🐛 Fix` | 버그 수정 |
| `📝 Docs` | 문서 수정 |
| `⚡️ Style` | 코드 포맷팅, 코드 변경 없음 |
| `♻️ Refactor` | 코드 리팩토링 |
| `🧪 Test` | 테스트 코드 추가/수정 |
| `🏗️ Chore` | 빌드, 패키지, 설정 등 기타 변경 |
| `🎨 Design` | UI, CSS 변경 |
| `💡 Comment` | 주석 추가 및 수정 |
| `🚚 Rename` | 파일 또는 폴더 이름 변경 |
| `🔥 Remove` | 파일 삭제 |

</details>

<br />

## 👥 팀

| 이름 | 역할 | 담당 |
| --- | --- | --- |
| 김성현 | PM · Infra | 프로젝트 관리, 인프라 · CI/CD |
| 가상용 | Frontend | 웹 화면 · 체인 조회 연동 |
| 김초아 | AI | 이미지 생성 · 태깅 · 프롬프트 코칭 |
| 서동호 | Backend | Spring 업무 서비스 · API |
| 차민지 | Backend · Blockchain | 토큰 · 시즌 · 작품 컨트랙트, 트랜잭션 추적 |
| **이연호** | **Backend · Blockchain** | **멘토링 에스크로 컨트랙트, 시즌 검증 CLI, 체인 연동 서버 · 키 관리** |

**Contact** — 이연호 [![GitHub](https://img.shields.io/badge/GitHub-leeyeonho95-181717?style=flat-square&logo=github&logoColor=white)](https://github.com/leeyeonho95)

<br />

<div align="center">
<sub>SSAFY 15기 특화 프로젝트 S15P21A302 · 원본 저장소는 SSAFY GitLab 에서 이전했습니다</sub>
</div>
