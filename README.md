# A302 블록체인 프로젝트
## 주제: 

## 📚 문서

프로젝트 전체에 걸치는 문서는 **[`docs/`](./docs/README.md)** 에 모은다.
한 파트 안에서만 쓰는 문서는 그 파트 폴더에 둔다.

| 문서 | 내용 |
| --- | --- |
| [docs/구현현황.md](./docs/구현현황.md) | **어디까지 붙었는지.** 파트별·기능별 반영 현황과 남은 작업 |
| [docs/API_명세서.md](./docs/API_명세서.md) | **Backend·ML 전체 endpoint 명세**와 서비스 간 불일치 현황 |
| [docs/기능목록.md](./docs/기능목록.md) | 기능 117개와 우선순위(P0~P3) |
| [docs/README.md](./docs/README.md) | 설계 문서 안내 |

파트별 문서는 각 폴더의 README에서 시작한다.

| 파트 | 문서 |
| --- | --- |
| Frontend | [01_Frontend/README.md](./01_Frontend/README.md) |
| Backend | [02_Backend/README.md](./02_Backend/README.md) · 상세 [02_Backend/docs/](./02_Backend/docs/README.md) |
| Chain | [03_Chain/README.md](./03_Chain/README.md) · 상세 [03_Chain/docs/](./03_Chain/docs/) |
| Test | [04_Test/README.md](./04_Test/README.md) |
| ML | [05_ML/README.md](./05_ML/README.md) |
| Infra | [06_Infra/README.md](./06_Infra/README.md) |

> API 경로나 상태를 바꾸면 [02_Backend/docs/api-specification.md](./02_Backend/docs/api-specification.md)
> 와 [docs/API_명세서.md](./docs/API_명세서.md) 를 **함께** 고친다. 한쪽만 고치면 다음 사람이 틀린 쪽을 본다.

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