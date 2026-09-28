# 제출물 (exec)

**S15P21A302 · 아크크(AICC)** — AI 창작물 블라인드 쌍대비교 투표 서비스

특화 프로젝트 제출 요구사항 4종이다. 작성 기준 2026-09-28, 운영 배포본 `prod-192` (커밋 `69a8f196`).

- 운영: <https://j15a302.p.ssafy.io/>
- 개발: <https://j15a302.p.ssafy.io/dev/>

---

## 목차

| # | 요구사항 | 파일 |
| --- | --- | --- |
| 1 | GitLab 소스 클론 이후 빌드·배포 문서 | **[01_빌드_및_배포_가이드.md](01_빌드_및_배포_가이드.md)** |
| 2 | 외부 서비스 정보 | **[02_외부_서비스_정보.md](02_외부_서비스_정보.md)** |
| 3 | DB 덤프 파일 최신본 | **[db/](db/)** · [db/README.md](db/README.md) |
| 4 | 시연 시나리오 | **[03_시연_시나리오.md](03_시연_시나리오.md)** |

### 1번 문서에 포함된 세부 항목

| 요구 | 해당 절 |
| --- | --- |
| 1) JVM·웹서버·WAS 종류와 설정값, 버전(IDE 포함) | **1장** 사용 제품과 버전 |
| 2) 빌드 시 사용되는 환경변수 상세 | **2장** 빌드 환경변수 (72개) |
| 3) 배포 시 특이사항 | **4-3장** 배포 시 특이사항 (6건) |
| 4) DB 접속 정보 등 주요 계정·프로퍼티 정의 파일 목록 | **5장** 주요 계정·프로퍼티가 정의된 파일 목록 |

---

## 시스템 구성 한눈에

```
브라우저 (React 19 + MetaMask)
   │ HTTPS
호스트 nginx 1.24 :443
   ├── /        → frontend (nginx)
   ├── /api/    → gateway (nginx) ──┐
   └── /dev/... → dev 스택          │
                                    ▼
                      업무 서비스 6 + backend (Spring Boot 4.1.1 / Java 21)
                        identity · artwork · evaluation
                        blockchain · studio · mentoring
                                    │
                      PostgreSQL 17 (schema 6개) · Blockchain 전용 DB
                      Redis 8 · MinIO · RabbitMQ 3.13
                                    │
                      RabbitMQ 큐 ──▶ GPU 서버 (SDXL · CLIP · Ollama)
                                                    └──▶ GMS → OpenAI
                      chain-listener ──▶ SSAFY 체인 (chainId 31221)
```

아키텍처 상세는 [`06_Infra/architecture.md`](../06_Infra/architecture.md) (Mermaid)
또는 [`06_Infra/architecture.drawio`](../06_Infra/architecture.drawio) 를 본다.

### 기술 스택 요약

| 구분 | 스택 |
| --- | --- |
| 프론트엔드 | React 19.2 · TypeScript 6.0 · Vite 8.2 · Tailwind 4.3 · viem 2.56 |
| 백엔드 | Java 21 (Temurin) · Spring Boot 4.1.1 · Tomcat 11 (내장) · Gradle 9.7.1 |
| 아키텍처 | MSA — 업무 서비스 6 + Gateway(nginx) + 화면 조립용 backend |
| DB | PostgreSQL 17 (서비스별 schema · 제한 계정) · Flyway V56 |
| AI | Python 3.11 · FastAPI 0.115 · CLIP · SDXL · Ollama |
| 블록체인 | Solidity 0.8.24 · Hardhat 2.22 · OpenZeppelin 5.1 · 컨트랙트 5종 |
| 인프라 | Ubuntu 24.04 · Docker 29.7 · nginx 1.24 · Jenkins |

---

## 설계 불변 규칙

이 다섯 가지는 설계 결정이다. 문서를 읽을 때 배경이 된다.

1. **DB 에 쓰는 주체는 Spring 하나다.** Node·FastAPI 는 PostgreSQL 에 직접 붙지 않는다.
2. **개인키는 서버에 없다.** 사용자 트랜잭션은 브라우저의 MetaMask 가 서명한다.
   서버 지갑은 정산용으로 `chain-listener` 에만 있다.
3. **체인 이벤트 처리는 멱등하다.** `tx_hash + log_index` 가 유니크 키다.
4. **외부에 열린 포트는 22 / 80 / 443 뿐이다.**
5. **온체인에 올리는 것은 최소한이다.** 투표는 오프체인에 쌓고 시즌 종료 시 머클루트 1건만 봉인한다.

---

## 읽는 순서

- **처음 빌드한다** → 1번 문서 3장(로컬 빌드) → 6장(신규 환경 구성)
- **외부 서비스를 새로 발급받는다** → 2번 문서 10장 체크리스트
- **DB 를 복원한다** → `db/README.md` 3장
- **시연을 준비한다** → 3번 문서 0장(사전 준비)을 **시연 전날** 읽는다

---

## 남은 작업

| 항목 | 내용 |
| --- | --- |
| **IDE 버전** | 1번 문서 1-7 절. 저장소에서 확인할 수 없어 팀원이 직접 기재해야 한다 |
| **DB 덤프 파일** | `db/` 에 파일 배치 필요. 절차는 `db/README.md` 2장 |
| **GMS 이미지 모델** | prod GPU AI 서버가 구버전이라 `gms-image` 모델만 실패한다. 시연에서는 다른 모델을 쓴다 |
