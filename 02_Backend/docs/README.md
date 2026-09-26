# Backend 문서 안내

문서는 두 층으로 나눈다. **공통 문서**는 기능과 무관하게 전체에 적용되는 규칙이고 이 디렉터리 바로 아래에 둔다. **기능 문서**는 `features/<기능>/`에 모은다. 기능 문서는 공통 문서를 참조할 수 있지만 공통 문서는 특정 기능의 세부를 담지 않는다.

저장소 전체에 걸치는 문서(다른 파트와의 계약, 프로젝트 구현 현황)는
[`docs/`](../../docs/README.md)에 있다. Backend endpoint의 정본은 여전히 이 폴더의
[api-specification.md](api-specification.md)이고, `docs/API_명세서.md`는 그것을 요약해
ML·listener와 나란히 두는 문서다. **경로가 바뀌면 둘 다 고친다.**

## 공통 문서

| 문서 | 역할 |
| --- | --- |
| [api-specification.md](api-specification.md) | 전체 API 경로·상태의 단일 정본. 기능별 상세는 각 기능의 `api.md`로 위임 |
| [frontend-api-contract.md](frontend-api-contract.md) | Frontend가 따르는 응답 형식과 호출 규칙 |
| [common-api.md](common-api.md) | 공통 응답·오류·보안·OpenAPI 기반의 구현 현황 |
| [api-design.md](api-design.md) | 애플리케이션 구조와 API 설계 원칙 |
| [domain-policy.md](domain-policy.md), [state-machine.md](state-machine.md) | 초기 설계의 업무 규칙과 상태 전이. 기능 문서가 있으면 그쪽이 우선 |
| [integration-design.md](integration-design.md) | AI·Blockchain 연동 계약 초안 |
| [features/msa-migration-design.md](features/msa-migration-design.md) | 모듈러 모놀리스에서 서비스별 Spring Boot 애플리케이션으로 전환하는 목표·경계·순서 |
| [features/blockchain-internal-api.md](features/blockchain-internal-api.md) | MSA 서비스가 Blockchain Service를 호출하는 내부 HTTP 계약 |
| [database/](database/README.md) | 목표 ERD와 Flyway 확장 계획 |
| [decisions.md](decisions.md) | 날짜별 설계 결정과 미결 항목(D 번호) |
| [sprint-plan.md](sprint-plan.md) | Story 단위 작업 계획과 완료 조건 |
| [local-setup.md](local-setup.md) | 로컬 실행 환경 |
| [verification/](verification/README.md) | Jira 이슈별 검증 기록 |

## 기능 문서

| 기능 | 디렉터리 | 상태 |
| --- | --- | --- |
| Identity — 사용자, JWT, OAuth 로그인 | [features/identity/](features/identity/README.md) | 구현 완료 (S15P21A302-175) |
| Artwork — 작품 업로드, 갤러리, Style·Tag | [features/artwork/](features/artwork/README.md) | 구현 완료 (S15P21A302-176, 177). Rating 필드 연동은 Evaluation과 함께 |
| Evaluation — 투표, Rating, Ranking, Snapshot, 안목 게임 | [features/evaluation/](features/evaluation/README.md) | 업무 API(`/api/play/**`)와 Rating·랭킹 조회(`/api/works/{id}/rating`, `/api/rankings/**`) 구현 완료. Snapshot·시즌 봉인과 안목 게임은 미착수 |
| Blockchain — 보상·WorkRegistry와 listener 연동 | [보상](features/blockchain-reward-design.md), [작품 등록](features/work-registry-design.md) | 가입·세션 보상과 승인 작품의 WorkRegistry 요청·제출·receipt 확정 구현 완료. 등록 조건의 moderation 게이트는 **모델 판정 또는 관리자 승인**이다(2026-09-21) |
| Blockchain — 안목 게임 보상 | [게임 보상](features/game-reward-design.md) | `app` 어댑터 연결 완료(2026-09-22). **실제 체인 검증은 대기** — 설계 문서 §11. 게임 API 응답에 보상 상태를 싣는 건은 FE 계약이라 열려 있다(§8) |
| AI 분석·관리자 검수 — 태깅·유해 판정과 승인·반려 | [AI 연동 설계](features/ai-analysis-integration-design.md) | 분석 파이프라인과 관리자 검수(`/api/admin/works`) 구현 완료. 이의신청은 미착수 |

각 기능 디렉터리는 다음 파일을 갖는다.

| 파일 | 내용 |
| --- | --- |
| `README.md` | 범위, 정책, 데이터 모델, 모듈 구조, 구현 순서, 미결 항목 |
| `api.md` | endpoint별 요청·처리·응답·오류 상세 |
| 그 외 `<주제>.md` | 커밋 단위 구현 계획처럼 범위가 큰 주제의 상세. `README.md`에서 링크한다 |

## 문서를 고칠 때

- API 경로나 상태가 바뀌면 `api-specification.md`와 해당 기능의 `api.md`를 함께 고친다.
- 설계 결정은 `decisions.md`에 날짜와 상태(사용자 결정 / 설계 결정 / 제안)를 붙여 기록한다.
- 이슈가 끝나면 `verification/TEMPLATE.md`를 복사해 검증 기록을 남긴다.
- 다른 브랜치가 크게 고친 파일은 머지 전에 손대지 않는다. 필요한 내용은 기능 문서에 적어 두고 머지 후 옮긴다.
