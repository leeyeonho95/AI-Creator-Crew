# 프로젝트 설계 문서

현재 서비스는 AI 이미지 비교·평가와 학습을 연결하는 AICC(AI Creator Crew)다.

- [자동 태깅 AI 서버 연동 명세](tagging-api.md) — BE 가 `/analyze` 를 붙일 때 볼 문서
- [AI 코칭](ai-coaching.md)
- [백엔드 설계 안내](../02_Backend/README.md)
이 폴더에는 **한 파트에 속하지 않는 문서**만 둔다. 한 파트 안에서만 쓰는 문서는
그 파트 폴더에 둔다.

## 전체 문서

| 문서 | 내용 | 갱신 |
| --- | --- | --- |
| [구현현황.md](구현현황.md) | 파트별·기능별 반영 현황과 남은 작업. **코드 기준** | 2026-09-18 |
| [API_명세서.md](API_명세서.md) | Backend·ML 전체 endpoint와 서비스 간 불일치 현황 | 2026-09-18 |
| [기능목록.md](기능목록.md) | 기능 117개와 우선순위(P0~P3) | — |

## 파트 문서로 가는 길

| 파트 | 문서 |
| --- | --- |
| Frontend | [01_Frontend/README.md](../01_Frontend/README.md) |
| Backend | [02_Backend/README.md](../02_Backend/README.md) · 상세 [02_Backend/docs/](../02_Backend/docs/README.md) |
| Chain | [03_Chain/README.md](../03_Chain/README.md) · 상세 [03_Chain/docs/](../03_Chain/docs/) |
| ML | [05_ML/README.md](../05_ML/README.md) |
| Infra | [06_Infra/README.md](../06_Infra/README.md) |

자주 찾는 Backend 문서:

- [전체 API 명세](../02_Backend/docs/api-specification.md) — Backend endpoint의 정본
- [기획 변경과 미정 결정](../02_Backend/docs/decisions.md)
- [Spring Boot Story 계획](../02_Backend/docs/sprint-plan.md)

## 고칠 때

- API 경로나 상태가 바뀌면 [api-specification.md](../02_Backend/docs/api-specification.md)
  와 [API_명세서.md](API_명세서.md) 를 **함께** 고친다. 한쪽만 고치면 다음 사람이 틀린 쪽을 본다.
- 기능이 실제로 붙으면 [구현현황.md](구현현황.md) 의 표와 남은 작업 목록을 같이 옮긴다.

원격 Jira와 외부 서비스의 실제 상태는 이 문서에서 보증하지 않는다.
