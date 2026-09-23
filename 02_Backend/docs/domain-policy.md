# 도메인 정책

정책의 확정/제안 구분과 미정 값은 [결정 목록](decisions.md)을 따른다. 이하 세부 처리 규칙은 명시된 기획을 구현하기 위한 설계 제안이다.

## 서비스와 책임

Topic → Artwork → AI Tagging → A/B 비교 → Rating/Ranking → Token → Prompt/Mentoring → 재제작이 핵심이다. A/B 월드컵은 탈락 토너먼트가 아니다. 선택지는 A/B/Skip이며 무승부는 없다.

Spring은 업무 데이터·권한·트랜잭션·외부 연동 상태를 소유한다. AI 담당은 추론·태깅·패턴 코칭·생성, Blockchain 담당은 Merkle Tree·컨트랙트·전송·체인 검증, Infra는 배포·네트워크·비밀 값 주입을 맡는다.

## User/Auth

- USER는 Creator와 투표자를 겸한다. ADMIN은 Topic·신고·제재·운영 복구를 담당한다. COMPANY 역할은 제외한다.
- Mentor는 별도 로그인 역할이 아니라 Rating 등 근거와 정책 버전을 가진 자격이다.
- 사용자 ID·역할은 인증 주체에서 결정한다. 본문 userId로 권한을 부여하지 않는다.
- `(provider, provider_user_id)`는 유일하며 최초 로그인 동시 요청에도 User를 중복 생성하지 않는다. 이메일은 병합 키가 아니다.
- AICC 닉네임은 trim 기준 2~12자이며 대소문자를 무시하고 유일하다. 외부 Provider 닉네임이 충돌하면 사용 가능한 AICC 닉네임을 별도로 선택한다.
- 활성 사용자만 쓰기 가능하다. 정지·탈퇴 사용자의 공개 기록 보존 범위는 D13에서 결정한다. Wallet은 회원가입 요건이 아니다.

## Topic

> 2026-09-14: Topic은 후순위 확장으로 보류됐다. 테이블 정의는 ERD에 남기되 FK·API·상태 전이는 구현하지 않는다. 아래 내용은 보존용이다. 현재 평가 범위는 대표 STYLE이며 정책은 [Evaluation 설계](features/evaluation/README.md)를 따른다.

- 관리자 생성은 D03의 제안이다. 제목, 설명, 평가 기준, 등록 시작/종료, 투표 시작/종료, 업로드 규칙을 저장한다.
- 등록과 투표 기간은 각각 `[start, end)`로 검증한다. 두 기간을 반드시 순차로 제한하지 않는다. 제안상 등록 기간은 투표 종료 이전에 끝나야 한다.
- lifecycle과 시간별 `canSubmit`, `canVote`를 분리한다. 상태만 보고 마감 이후 쓰기를 허용하지 않는다.
- 공개 후 평가 규칙은 버전으로 고정한다. 투표 종료 시 FINALIZING으로 진입하여 새 표를 차단한 뒤 처리 중 표의 커밋을 기다린다.
- Snapshot에 포함할 유효 표 집합과 cutoff를 고정하고 Rating 처리 완료를 확인한 다음 최종 Ranking을 저장한다.

## Artwork/Storage/Prompt

- Artwork는 Creator가 소유하는 독립 작품이며 nullable `topic_id`로 범위를 표현한다. `topic_id IS NULL`이면 일반 작품, 값이 있으면 해당 Topic에서 신규 등록된 작품이다. 하나의 Artwork는 최대 한 Topic에만 속한다.
- 생성 정보는 별도 1:1 메타데이터로 저장한다. Prompt는 기본 비공개다. 공개 목록·상세·Pair·로그·AI Tagging 요청에 원문을 섞지 않는다.
- 소유자는 본인 Prompt를 볼 수 있고 구매자는 확정된 열람권으로 별도 API에서 조회한다. 판매 여부와 원문 접근 권한은 다르다.
- 파일 바이너리는 객체 저장소, DB에는 소유자·객체 키·MIME·크기·해상도·해시를 저장한다. 서명 URL 만료와 무관하게 객체 키를 식별자로 유지한다.
- 일반 등록은 Topic 검사 없이 `topic_id = null`인 `UPLOAD_PENDING` Artwork·Metadata·전용 객체 키를 만든다. Topic 화면에서 등록하면 참가 기간을 검사하고 생성 시점부터 `topic_id`가 설정된 새 Artwork를 만든다.
- 브라우저는 백엔드를 거치지 않고 해당 URL로 S3에 직접 업로드한다. 완료 요청을 받으면 백엔드가 S3에서 객체 존재, 키, 실제 크기와 MIME을 확인하고 `ACTIVE`로 전환한다.
- 완료 시 Artwork를 `ACTIVE`로 바꾼다. 만료 시 `UPLOAD_EXPIRED`로 바꾸고 해당 객체를 정리한다. 기존 일반 작품을 Topic에 참가시키는 기능은 제공하지 않는다.
- `topic_id`는 생성 시 서버가 API 경로에서 결정하며 생성 이후 변경·해제하지 않는다. Topic 작품은 모두 신규 작품이므로 해당 범위의 동일한 초기 Rating으로 시작한다.
- 평가 시작 후 이미지/Prompt 교체는 금지하는 안을 제안한다. 수정 작품은 재등록하여 과거 표의 의미를 보존한다. 관리자 숨김/철회와 원본 삭제는 구분하고 봉인된 증거를 덮어쓰지 않는다.

## Tagging

Style은 별도 도메인 테이블로 분리하지 않고 `tags.category = 'STYLE'`인 Tag로 관리한다. 피사체·분위기 등 다른 분류도 Tag category로 구분한다. Style 같은 불변 Tag와 피사체·분위기 같은 가변 Tag를 분류하고, 분석 taxonomy/model 버전과 confidence를 남긴다. 불변은 스타일 분류의 의미이며 모델 재분석 자체를 금지한다는 뜻은 아니다.

Job 성공·실패는 Artwork 공개 상태와 분리한다. 첫 Sprint에서는 태깅 실패에도 등록·조회가 가능하고, 평가 풀은 성공한 작품만 사용하는 안이다. 동일 Job 응답을 중복 반영하지 않으며 오래된 분석 결과가 최신 결과를 덮어쓰지 않게 revision을 비교한다.

## Pair/Vote/Mission

- 일반 투표는 `topic_id IS NULL`인 작품끼리, Topic 투표는 같은 `topic_id`의 작품끼리 배정한다. 서로 다른 ACTIVE 작품과 유사 Tag를 기준으로 하며 후보 부족 시 명시적인 no-pair 결과를 반환한다.
- 논리적 Vote Session과 미완료 Pair는 DB에 만들지 않는다. Redis TTL Session이 사용자·투표 범위·진행 수와 최대 3개의 선발급 Pair를 묶고, 각 Pair는 작품 A/B, 발급 시각과 난수 token을 가진다. 새로고침에는 같은 미완료 Pair를 반환한다.
- Pair 선택 요청이 유효하면 실제 Vote를 PostgreSQL에 즉시 저장한 뒤 Redis Pair를 한 번만 소비하고 Session 진행 수를 갱신한다. Session 만료가 이미 저장된 Vote를 삭제하지 않는다.
- Session 완료 요청은 멱등하게 처리하여 재요청에 기존 결과를 반환하고 보상을 중복 지급하지 않는다. 완료된 Session에는 새 Pair 발급과 추가 Vote를 허용하지 않는다.
- Creator·모델·Prompt·중간 Rating은 Pair 응답에서 제외한다. 자기 작품 제외와 이미 완료한 조합의 재노출 기간은 D06에서 확정한다.
- 제출 시 서버가 인증 사용자, Redis Pair token, 범위, Topic 기간, 만료, 선택 작품 포함 여부를 검증한다. 성공한 token은 한 번만 소비하며 실제 제출 결과만 `votes`에 저장한다.
- Vote 저장, 양쪽 Rating/History 갱신, 일일 Mission 진행도 증가는 한 DB 트랜잭션에서 처리한다. 동일 작품은 ID 순서로 잠가 동시 업데이트 손실·교착을 줄인다.
- Skip은 Vote로 기록하되 Rating·승패·유효 투표 Mission count·평가 Batch에서 제외하는 안이다.
- 투표 횟수를 제한하는 Session은 없다. `user_mission_progress`는 사용자의 해당 기간 첫 유효 투표에서 지연 생성하고 목표 도달 후에도 투표를 계속 허용한다. `(user_id, mission_code, period_date)`를 유일하게 하며 완료·보상은 한 번만 처리한다.

## Rating/Ranking/Snapshot

Rating은 작품의 누적 평가 점수다. 일반 작품 Ranking은 일반 범위의 현재 Rating 정렬이고, Topic Ranking은 해당 Topic 작품의 현재 Rating 정렬이다. 알고리즘은 `RatingCalculator` 경계로 교체하며 알고리즘 버전·전후 값·처리 순서를 기록한다. 순서 의존 알고리즘의 재계산은 저장된 처리 순서를 사용한다.

현재 Ranking은 `artwork_ratings`를 정렬해 계산하는 조회 모델이며 별도 실시간 Ranking 테이블을 두지 않는다. Topic 종료 시에만 최종 Snapshot을 만들어 불변 증거로 보존한다. Snapshot에는 작품별 Rating, 승패/비교 수, 순위, 대상 수, 상위 % 계산 규칙, cutoff, 알고리즘/스키마 버전이 필요하다. 최소 비교 수 미달 작품은 자격 미달과 순위 미산정을 명시한다.

`votes`는 사용자의 원본 선택 이벤트, `artwork_ratings`는 고빈도 현재값, `rating_history`는 각 Vote에 실제 적용한 작품별 전후 점수다. 세 책임을 나누어 대량 Vote 적재, 현재 순위 조회, 변화 이력 조회와 재처리 검증이 서로 다른 인덱스·보존 정책을 갖게 한다.

확정 후 정정은 원본 수정 대신 새 버전과 정정 사유를 남긴다. Portfolio는 확정 결과와 검증 상태를 함께 표시한다. 봉인 실패가 확정 Ranking을 무효로 만들지는 않지만 검증 완료로 표시하면 안 된다.

## Token/학습 거래

Token은 현금화·외부 거래 목적이 없는 학습 재화다. ERC-20을 선택하더라도 전송 제한과 내부 재화 정책의 일치 여부는 D09에서 확인한다. Spring의 TokenService는 Provider를 통해 지급/소비/이전을 요청하고 업무 이력을 DB에 보존한다.

- 사용자 잔액의 정본은 선택한 Provider 하나다. Blockchain 사용 시 DB 잔액은 캐시이며 DB와 체인에 동시에 이중 차감하지 않는다.
- Prompt 구매에는 구매자, Creator, 작품, 고정 가격, 통화/단위, 멱등 키가 필요하다. 소비와 Creator 지급을 하나의 거래로 추적한다.
- DB Provider는 잔액 검증·차감·입금·원장·열람권 부여를 한 트랜잭션으로 처리한다. 잔액 음수와 중복 구매를 DB 제약/잠금으로 방지한다.
- Blockchain Provider는 확인 전 PENDING이며 확정된 성공에만 열람권을 부여한다. 타임아웃은 실패 확정이 아니므로 조회·조정 후 재시도한다.
- 신고/환불은 원거래를 지우지 않고 반대 방향 거래를 연결한다. 이미 열람한 원문을 회수할 수 없으므로 환불 기준·판매자 잔액 부족·열람권 유지 정책을 결정해야 한다.

## Mentoring 및 확장

질문은 작성자·이미지·본인 Prompt와 공개 범위를 가진다. 자격이 유효한 Mentor만 답변할 수 있게 하고 자격 근거/정책 버전을 기록한다. 채택은 질문 소유자가 해당 질문의 답변 하나에 수행하며 동시 채택을 방지한다. 유료 답변은 Prompt와 같은 결제/권한 경계를 사용한다. 질문 공개와 Prompt 공개를 자동으로 동일시하지 않는다.

CreatorProfile은 User·Artwork·Snapshot·Mentoring에서 조합하는 조회 모델로 시작한다. 별도 중복 테이블은 필요할 때 도입한다. Game은 과거 확정 Snapshot을 정답 기준으로 사용한다. AI Mentoring은 타인의 비공개 Prompt 원문을 반환하지 않고 허용된 구조적 패턴만 사용한다. AI Studio/Guide와 Game은 P1이다.

## 공통 운영 원칙

UTC 저장, 서버 시각 검증, 입력 검증, 권한별 DTO, 목록 페이지네이션을 적용한다. DB 커밋과 외부 호출 사이에는 영속 Job/Outbox와 멱등 소비로 유실을 복구한다. 비밀 값/개인키/Prompt 원문을 로그에 남기지 않는다. 투표·거래·봉인 원본은 hard delete/cascade 대상에서 제외하는 안이며 개인정보 분리·보존 기간은 D13에서 확정한다.
