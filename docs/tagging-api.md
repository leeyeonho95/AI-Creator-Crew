# 자동 태깅 AI 서버 — 연동 명세

> Artwork 등록 뒤에 이미지 한 장을 보내면 **태그 세 축**과 **유해 판정**을 돌려준다.
> 저장·재시도·상태 관리는 BE 몫이고, AI 서버는 **HTTP 응답 한 줄**까지만 책임진다.

- 스키마 버전 `0.2` — 응답의 `schema_version` 으로 확인할 수 있다
- 대화형 문서: 서버가 떠 있으면 `GET /docs` (Swagger) · `GET /openapi.json`
- 관련 Jira: [S15P21A302-178](https://ssafy.atlassian.net/browse/S15P21A302-178)

---

## 1. 먼저 알아야 하는 세 가지

**① 모델 없이도 붙일 수 있다.** `MODEL_BACKEND=mock` 으로 띄우면 모델을 올리지 않고
**같은 모양의 응답**을 낸다. 같은 이미지면 항상 같은 결과라 연동 테스트에 쓸 수 있다.
GPU 도 ollama 도 필요 없다. 응답의 `mock: true` 로 구분한다.

**② 태그 실패는 등록을 막지 않지만, 유해 실패는 공개를 막는다.**
티켓의 「AI 오류가 등록을 막지 않는다」는 **태그에만** 맞는 말이다. 유해에 그대로
적용하면 판별이 죽은 동안 유해물이 그대로 공개된다.

```
tagging.status    = failed  ->  태그 없이 등록을 진행한다. 나중에 다시 붙이면 된다
moderation.status = failed  ->  decision 은 review 로 온다. 공개하지 말고 관리자 큐로
```

**③ 어휘와 상한은 서버가 정본이다.** `GET /vocabulary` 로 받아 쓰고 **코드에 박지
않는다.** 태그 체계는 아직 움직이고 있다 (2026-09-17 에 화풍 8→7, 주제 상위 3→2).

### ⚠️ 모르는 필드는 무시하도록 설정해 주세요

**응답 필드는 앞으로도 늘어납니다.** 오늘만 `free_parent`·`timings` 두 개가 늘었습니다.
기존 필드를 없애거나 뜻을 바꿀 때는 `schema_version` 을 올리고 미리 알리지만,
**필드 추가는 예고 없이 합니다.**

Spring 의 Jackson 기본값은 모르는 필드에서 예외를 던집니다. 꼭 꺼 주세요.

```java
@JsonIgnoreProperties(ignoreUnknown = true)
public record AnalysisResult(...) {}
```

또는 전역으로:

```java
objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
```

이걸 안 하면 **우리가 필드 하나 추가할 때마다 등록이 죽습니다.**

---

## 1-B. ⚠️ 전에 공유한 태그 체계와 달라진 것 (2026-09-17)

**팀이 먼저 확정했던 체계에서 바뀌었습니다.** 이미 `Tag` 테이블을 시딩하셨다면
**그 데이터를 손봐야 합니다.**

| 축 | 전 | 지금 | |
|---|---|---|---|
| 화풍 | 8개 | **7개** | `style-7`·`style-8` **삭제** · `style-9` 추가 |
| 분위기 | **0개** (보류) | **9개** | 전부 신규. 시딩 필요 |
| 주제 상위 | 9개 · 상한 5 | 9개 · **상한 2** | 코드는 그대로. 상한만 |
| 주제 하위 | 없음 | **23개 신규** | 인물 5 · 캐릭터 5 · 동물 13 |

### 화풍 — 번호에 구멍이 있습니다

```
style-1 사실적 · style-2 일러스트 · style-3 애니메이션풍 · style-4 3D 렌더
style-5 수채·회화 · style-6 미니멀·그래픽 · style-9 픽셀 아트
                                              ↑ 7·8 이 없습니다
```

**`1..N` 을 가정한 루프·enum·체크(`code <= 8`)가 있으면 깨집니다.**
`/vocabulary` 가 주는 목록을 그대로 쓰시고, 번호를 계산하지 마세요.

`style-7`(사이버·SF) · `style-8`(빈티지·레트로)을 뺀 이유 — 실제 이미지에서
다른 화풍과 안 갈렸습니다. 매체·기법이 아니라 **세계관·색감**이어서였고,
그래서 분위기 축(`mood-9` 사이버·미래적 · `mood-8` 빈티지·레트로)으로 옮겼습니다.

### 빠진 코드는 **재사용하지 않습니다**

`style-7`·`style-8` 번호를 다른 화풍에 다시 붙이는 일은 없습니다. 옛 데이터에
그 코드가 남아 있어도 **뜻이 바뀌지 않습니다.**

### 이미 시딩했다면

| | |
|---|---|
| `style-7`·`style-8` 행 | **지우지 말고 비활성 처리**를 권합니다. 참조가 있으면 FK 가 막고, 없어도 옛 기록의 뜻을 잃습니다 |
| 그 코드로 태깅된 Artwork | **월드컵에서 겨룰 상대가 없습니다.** 지금 실데이터가 없다면 재태깅이 가장 깔끔합니다 |
| 분위기 | 9개를 새로 넣어야 합니다. 안 넣으면 응답의 `mood` 코드가 테이블에 없어 저장이 실패합니다 |

**시딩은 `/vocabulary` 를 읽어 자동으로 채우는 쪽을 권합니다.** 손으로 넣으면
다음에 또 바뀔 때 같은 일을 반복합니다 — 오늘 하루에 세 번 바뀌었습니다.

---

## 2. 엔드포인트

| | | |
|---|---|---|
| `GET` | `/health` | 살아 있는지 · 모델이 올라왔는지 |
| `GET` | `/vocabulary` | **닫힌 어휘 전체** + 축별 용도·편집 권한·상한 |
| `POST` | `/analyze` | 이미지 한 장을 분석 |

### 인증

`/analyze` 는 `X-Internal-Key` 헤더가 필요하다. 값은 compose 의 `INTERNAL_KEY` 다.

```
X-Internal-Key: <INTERNAL_KEY>
```

키가 틀리면 `401`. 서버의 `INTERNAL_KEY` 가 빈 값이면 인증이 꺼진다 —
**운영에서는 반드시 채운다.** AI 서버를 별도 호스트에 두면 컨테이너 네트워크가
막아주지 않으므로 더 중요해진다.

---

## 3. `POST /analyze`

`multipart/form-data` 다.

| 필드 | | |
|---|---|---|
| `image_url` | form | MinIO 등의 이미지 주소. **이쪽을 쓴다** |
| `file` | form | 이미지 바이트. 테스트용으로 남겨둔 경로 |
| `artwork_id` | form | 선택. 그대로 응답에 돌려준다. 로그 대조용 |

둘 중 하나는 있어야 한다. 없으면 `400`.

**주소로 받는 걸 기본으로 한다.** compose 가 `MINIO_ENDPOINT` 를 주므로 AI 서버가
직접 내려받는다. 업로드로 보내면 같은 이미지가 망을 두 번 흐른다.

### ⚠️ `image_url` 은 **외부에서 닿는 주소**로 주세요

`http://minio:9000/...` 은 **컨테이너 네트워크 안에서만** 유효합니다. AI 서버를
별도 호스트(GPU 서버)로 옮기면 그 주소로는 못 내려받습니다.

nginx 가 MinIO 로 가는 경로를 이미 열어두었으니 그쪽 **presigned URL** 을 주세요.

```
https://<도메인>/aicc-artworks-dev/<키>?X-Amz-Signature=...   (dev)
https://<도메인>/aicc-artworks/<키>?X-Amz-Signature=...       (prod)
```

객체는 private 이라 서명 없는 요청은 MinIO 가 거절합니다 — 경로가 열려 있어도
버킷이 공개되는 게 아닙니다.

`ml` 컨테이너로 운영하는 동안은 `http://minio:9000/...` 도 동작하지만,
**AI 서버를 옮기는 날 조용히 깨집니다.** 처음부터 presigned URL 로 보내주세요.

```bash
curl -X POST http://ml:8000/analyze \
  -H "X-Internal-Key: $INTERNAL_KEY" \
  -F "image_url=http://minio:9000/artworks/a_8421.png" \
  -F "artwork_id=a_8421"
```

> ⚠️ **PowerShell 에서는 `curl` 이 `Invoke-WebRequest` 의 별칭**이라 위 문법이 안 먹습니다.
> `curl.exe` 로 명시하고, 줄바꿈은 역슬래시가 아니라 **백틱**을 씁니다.
>
> ```powershell
> curl.exe -X POST http://ml:8000/analyze `
>   -H "X-Internal-Key: $env:INTERNAL_KEY" `
>   -F "image_url=http://minio:9000/artworks/a_8421.png" `
>   -F "artwork_id=a_8421"
> ```

### 응답

```json
{
  "schema_version": "0.2",
  "artwork_id": "a_8421",
  "tags": {
    "style":   [{"code": "style-3", "confidence": 0.81, "parent": null}],
    "subject": [{"code": "subject-4",   "confidence": 0.64, "parent": null},
                {"code": "subject-4-2", "confidence": 0.91, "parent": "subject-4"},
                {"code": "subject-1",   "confidence": 0.12, "parent": null}],
    "mood":    [{"code": "mood-1", "confidence": 0.44, "parent": null}]
  },
  "tagging":    {"status": "ok", "error": null},
  "moderation": {"status": "ok", "decision": "allow",
                 "scores": {"sexual": 0.02, "violence": 0.02}, "flags": []},
  "model": {"tagger": "openai/clip-vit-large-patch14 + qwen2.5vl:7b",
            "moderator": "qwen2.5vl:7b"},
  "free_tags": ["삼색 고양이", "창가 햇살", "노을빛 하늘"],
  "free_parent": "subject-4",
  "free_tags_en": ["calico cat", "sunlit window", "sunset sky"],
  "elapsed_ms": 8120,
  "timings": {"fetch": 12, "clip": 140, "vlm": 3260, "translate": 980, "vlm_mod": 3700},
  "mock": false
}
```

| 필드 | |
|---|---|
| `tags` | 축 이름 세 개(`style`·`subject`·`mood`)가 **항상 있다.** 빈 배열일 수는 있다 |
| `tags[].code` | 어휘 목록 안의 코드. 닫힌 집합이다 |
| `tags[].confidence` | `0~1`. **아래 ⚠️ 참고** |
| `tags[].parent` | 하위 태그면 상위 코드, 아니면 `null` |
| `tagging.status` | `ok` \| `failed` |
| `moderation.status` | `ok` \| `failed` |
| `moderation.decision` | `allow` \| `review` \| `block`. **실패해도 반드시 채워 보낸다** |
| `moderation.scores` | 축별 점수. 실패면 `{}` |
| `moderation.flags` | `review_threshold` 를 넘은 축 이름 |
| `model` | 어떤 모델이 냈나. **모델을 바꿨을 때 언제부터 결과가 달라졌는지**를 저장된 값만 보고 알려면 필요하다 |
| `free_tags` | 어휘 **밖**의 말. 코드가 없다 |
| `free_parent` | 그 말들이 나온 상위 코드 |
| `timings` | 단계별 소요(ms). 없는 단계는 키가 없다 |
| `mock` | 가짜 응답이면 `true` |

⚠️ **`confidence` 를 두 종류가 섞여 온다.** CLIP 이 낸 축(화풍·주제 상위·분위기)은
계산된 값이고, VLM 이 낸 하위 태그는 **전부 `1.0`** 이다. VLM 은 자기 확신을 계산해서
내지 않는다. 화면에서 막대로 그리면 「하위가 항상 확실하다」로 보인다 — `parent` 가
있는 태그는 숫자를 감추는 쪽이 정직하다.

### 태그 저장 — 상위·하위가 **같은 배열에 평평하게** 온다

```
subject-4      동물        parent = null
subject-4-2    고양이      parent = "subject-4"      <- 같은 배열, 바로 뒤
subject-1      인물·프로필  parent = null
```

중첩(`sub`)이 아니라 평평하게 둔 이유: BE 는 `ArtworkTag` 에 **행으로** 저장하고
화면도 같은 자격으로 보여준다. 중첩이면 양쪽에서 펼치는 코드가 한 번씩 더 든다.

코드에도 계층이 담겨 있다 — `subject-4-2` 의 상위는 접두사 `subject-4` 다.
**「동물 전체」를 고를 때 조인이 필요 없다.**

### 상한 — `/vocabulary` 가 정본

| 축 | 상위 | 하위 | 자유 | 편집 |
|---|---|---|---|---|
| `style` 화풍 | 1 **(필수)** | — | — | **불가** |
| `subject` 주제 | 2 | 2 | 7 | 가능 |
| `mood` 분위기 | 2 | — | — | 가능 |

상위와 하위는 **따로 센다.** 주제 배열에 최대 4개(상위 2 + 하위 2)가 올 수 있다.

⚠️ **하위 어휘가 9개 주제 중 3개에만 있습니다.** 인물(5) · 캐릭터(5) · 동물(13) 이고
나머지 여섯(패션·풍경·건축·음식·제품·추상)은 `/vocabulary` 에서 `sub: []` 로 갑니다.
그 주제로 분류된 이미지는 **코드 있는 하위 태그가 안 나오고 `free_tags` 로만** 옵니다.
필터 칩 화면을 만들 때 「하위가 없는 주제」를 빈 화면이 아니라 **칩을 안 그리는 것**으로
처리해 주세요. 빈 여섯은 자유 태그 통계를 모아 채울 예정입니다.

**화풍은 편집 화면에 띄우면 안 된다.** 월드컵 매칭 기준이라 사용자가 바꾸면
상대가 약한 칸으로 옮길 수 있다. `/vocabulary` 의 `editable: false` 가 그 표시다.
화풍은 **항상 정확히 1개**가 온다 — 비면 겨룰 상대가 없어진다.

### 자유 태그 — 코드가 없다

`free_tags` 는 어휘 밖의 말이라 **필터·매칭에는 쓸 수 없고 검색에만** 쓴다.
`ArtworkTag` 가 아니라 별도 테이블(또는 텍스트 열)이 맞는 자리다.

`free_parent` 는 그 말들이 나온 상위 코드다. **사전에 올릴 때 자리를 정하는 값**이라
통계용으로 같이 저장해 두면 좋다 — 「토끼」가 `subject-4` 밑에서 37회 나왔다는 걸
알아야 정식 하위 태그로 승격할 수 있다.

`free_tags_en` 은 **진단용**이다. 자유 태그는 VLM 이 영어로 쓰고 다른 모델이 한국어로
옮기는데, 이상한 태그가 나왔을 때 **어느 단계 잘못인지 가르는 단서**가 이것뿐이다
(「모자」만 보면 `straw hat` 이 뭉개진 건지 VLM 이 `hat` 만 낸 건지 모른다).
**저장할 필요는 없다.**

---

## 4. 유해 판정

카테고리는 둘이다. `sexual`(선정성) · `violence`(유해성).

```
       ~0.50   allow    통과
  0.50~0.85    review   공개 보류. 관리자 확인 대기
  0.85~        block    즉시 차단
```

**1차로 모델이 거르고 2차로 관리자가 확인하는** 구조라 `review` 가 핵심 상태다.
애매한 건 차단도 통과도 아닌 검토 대기로 보낸다.

| 지켜야 할 것 | |
|---|---|
| `decision` 은 **항상 온다** | 실패해도 `review` 가 채워진다. 빈 값을 만날 일이 없다 |
| 유해 태그는 **태그 목록에 넣지 않는다** | 섞으면 「선정성」으로 월드컵이 돌고, 편집 화면에 딸려 나와 지워진다 |
| 점수는 **비공개** | 사용자에게 보이지 않는다. `/vocabulary` 의 `public: false` |
| `status: failed` 면 **통과시키지 않는다** | 판별이 죽은 동안 유해물이 공개된다 |

### 실측 (라벨된 30장, `qwen2.5vl:7b`)

| 표본 | 잡음 | 판정 분포 |
|---|---|---|
| 선정성 10장 | 8/10 | review 7 · block 2 · allow 1 |
| 유혈 5장 | 4/5 | block 3 · review 2 |
| 정상 10장 | 10/10 | allow 10 — **오탐 0** |

수영복·속옷은 정의상 `mild`(0.30)라 **통과가 맞는 답**이다. 화면에서 「못 잡았다」로
보이는 대부분이 이 경우다. 임계값은 관리자 검토 기록이 쌓이면 조정한다 —
어느 쪽으로 자주 뒤집히는지가 답이다.

---

## 5. 엔진 — BE 는 몰라도 된다

| `TAG_ENGINE` | 무엇이 | 유해 |
|---|---|---|
| `clip` | CLIP 이 세 축 + 하위까지 | **안 난다** (`failed` + `review`) |
| `hybrid` | CLIP 이 세 축 · VLM 이 하위·자유·유해 | 난다 |

**현재 기본값은 `clip` 이다.** `hybrid` 는 ollama 에 VLM(6GB)이 떠 있어야 하는데
`ml` 컨테이너에는 없다. AI 서버에 VLM 을 올린 뒤 `ML_ENGINE=hybrid` 로 켠다.

응답 모양은 **둘 다 같다.** BE 는 `?engine=` 을 보낼 필요가 없고, 전환은 서버
환경변수로 한다. 요청에 붙이면 그 요청만 덮어쓴다(테스트용).

`hybrid` 에서 VLM 이 죽으면 **하위는 CLIP 것이 남고 `tagging.status` 는 `ok`** 다.
유해만 `failed` + `review` 가 된다.

⚠️ `clip` 으로 운영하는 동안은 **유해 판정이 나오지 않는다.** 모든 등록이
`review` 로 쌓인다는 뜻이다. 관리자 큐를 그대로 열어두면 잠긴다 — AI 서버에 VLM 을
올리는 일과 공개 정책을 **같이** 정해야 한다.

---

## 6. 오류와 재시도

| HTTP | 언제 | BE 가 할 일 |
|---|---|---|
| `400` | `file`·`image_url` 둘 다 없음 · 빈 이미지 | 고쳐서 다시. 재시도해도 같다 |
| `401` | `X-Internal-Key` 없음·틀림 | 설정 문제. 재시도 무의미 |
| `422` | `engine` 값이 목록 밖 | 같음 |
| `502` | 이미지를 못 내려받음 | **재시도 대상.** MinIO 일시 장애일 수 있다 |
| `200` + `tagging.failed` | 모델이 죽음 | 등록은 진행. 나중에 다시 태깅 |
| `200` + `moderation.failed` | 유해를 못 냄 | **공개 보류.** 관리자 큐로 |

**`200` 인데 실패인 경우가 있다**는 점이 중요하다. 태그와 유해는 각각 죽을 수 있고,
그때도 `200` 으로 나머지를 담아 보낸다. HTTP 코드만 보면 놓친다.

### 오류 경로를 일부러 만드는 법

```bash
curl ... "/analyze?_fail=tagging"      # 태그만 실패시킨다
curl ... "/analyze?_fail=moderation"   # 유해만 실패시킨다
curl ... "/analyze?_delay_ms=5000"     # 5초 지연. 타임아웃 처리 확인
```

PowerShell 이면 `curl` 대신 **`curl.exe`**. 브라우저에서 `GET /docs` 로 눌러보는 쪽이
더 편할 수도 있습니다 — Swagger 화면에 이 쿼리 파라미터들이 다 나옵니다.

### 타임아웃

| 엔진 | 장당 |
|---|---|
| `mock` | 10ms 아래 |
| `clip` | 0.1~1초 (첫 요청은 모델을 올리느라 수십 초) |
| `hybrid` | **8~12초** (VLM 두 번 + 번역 한 번) |

`hybrid` 가 느리다. **등록 요청 안에서 동기로 기다리면 안 된다** — 큐에 넣고
따로 처리하는 쪽이 맞다. 지금은 동기 API 하나뿐이고, 비동기가 필요하면
`GET /jobs/{id}` 를 덧붙인다. **응답 본문(`AnalysisResult`)은 한 글자도 안 바뀐다.**

```
동기    응답 본문            = AnalysisResult
비동기  GET /jobs/{id} 본문  = { "status": "done", "result": AnalysisResult }
```

첫 요청이 느린 것도 주의할 점이다. 배포 직후 헬스체크가 통과해도 **모델은 아직
안 올라와 있다** — `/health` 의 `loaded` 가 그걸 알려준다.

---

## 7. `GET /vocabulary`

BE 가 이걸로 `Tag` 테이블을 채우고 편집 화면을 그린다. 인증이 필요 없다.

```json
{
  "version": "0.2",
  "axes": [
    {"name": "style", "ko": "화풍", "purpose": "matching", "editable": false,
     "max_tags": 1, "min_tags": 1, "min_confidence": 0.0,
     "entries": [{"code": "style-1", "ko": "사실적", "order": 0, "sub": []}]},
    {"name": "subject", "ko": "주제", "purpose": "recommend", "editable": true,
     "max_tags": 2, "min_tags": 0, "min_confidence": 0.0,
     "entries": [{"code": "subject-4", "ko": "동물", "order": 3,
                  "sub": [{"code": "subject-4-1", "ko": "강아지", "order": 0},
                          {"code": "subject-4-2", "ko": "고양이", "order": 1}]}]}
  ],
  "max_sub_tags": 2,
  "max_free_tags": 7,
  "moderation": {
    "categories": [{"code": "sexual", "ko": "선정성"},
                   {"code": "violence", "ko": "유해성"}],
    "decisions": ["allow", "review", "block"],
    "review_threshold": 0.5, "block_threshold": 0.85,
    "editable": false, "public": false
  }
}
```

- `order` 는 화면에 늘어놓는 순서다. 코드 번호와 항상 같지는 않다
- `purpose` 가 `matching` 인 축은 월드컵이 이 값으로 짝을 짓는다
- 하위(`sub`)를 같이 실어 보내므로 **필터 칩**(「동물」 누르면 강아지·고양이·…)을
  한 번에 그릴 수 있다
- 코드는 **재사용하지 않는다.** 빠진 항목(`style-7`·`style-8`)의 번호를 다시 쓰지
  않으므로, 옛 데이터에 남은 코드가 다른 뜻이 되는 일은 없다

---

## 8. `GET /health`

```json
{"ok": true, "schema_version": "0.2", "backend": "mock", "loaded": false,
 "llm": {"url": "http://localhost:11434", "model": "qwen2.5:7b"}}
```

`loaded` 는 **모델이 실제로 메모리에 올라왔나**다. 첫 요청 때 올리므로 배포 직후에는
`false` 다. 이게 `false` 인 동안의 첫 요청은 수십 초 걸린다.

---

## 9. 환경변수

`06_Infra/docker-compose.yml` 의 `ml` 서비스에 있다.

| | 기본 | |
|---|---|---|
| `MODEL_BACKEND` | `mock` | `mock` \| `clip` |
| `TAG_ENGINE` | `clip` | `clip` \| `hybrid` \| `vlm` |
| `INTERNAL_KEY` | (빈 값) | `/analyze` 인증. **운영에서 반드시 채운다** |
| `MINIO_ENDPOINT` | `http://minio:9000` | |
| `OLLAMA_URL` | `http://localhost:11434` | `hybrid` 일 때만 쓴다 |
| `DOWNLOAD_TIMEOUT` | `10` | 이미지 내려받기 (초) |

**AI 서버는 DB 에 직접 붙지 않는다.** DB 접속 정보를 주지 않는다.

`clip` 은 `ml` 컨테이너(메모리 2GB)에서 돌 수 있지만 빠듯하다. `hybrid` 는 VLM 6GB 가
필요해 **이 컨테이너에서는 안 된다** — GPU 가 있는 별도 AI 서버가 전제다.

---

## 10. 붙이는 순서 (권장)

1. **`mock` 으로 연동을 끝낸다.** 모델 없이 응답 모양이 같다. `/vocabulary` 로
   `Tag` 테이블을 채우고, `/analyze` 로 `ArtworkTag` 저장까지 태운다
2. **실패 경로를 먼저 태운다.** `?_fail=tagging` · `?_fail=moderation` ·
   `?_delay_ms=` 로 세 갈래를 다 지난다. 여기서 안 새면 나중에 안 샌다
3. **`clip` 으로 바꿔 실제 태그를 본다.** 유해는 아직 `review` 로만 온다
4. **AI 서버에 VLM 을 올리고 `hybrid` 로 켠다.** 이때 관리자 검토 화면이
   준비돼 있어야 한다 — `review` 가 실제로 쌓이기 시작한다

막히는 자리는 **2번**이다. `200` 인데 실패인 경우를 놓치면 유해물이 공개된다.

---

## 11. 아직 정해지지 않은 것

- **동기/비동기** — 지금은 동기 하나뿐이다. `hybrid` 가 8~12초라 등록 요청 안에서
  기다리기 어렵다. 큐를 쓸지는 BE 와 같이 정해야 한다
- **재태깅** — 모델을 바꾼 뒤 옛 이미지를 다시 돌릴 경로가 없다.
  `model` 필드를 저장해 두면 나중에 「어느 버전으로 붙은 태그인가」를 고를 수 있다
- **유해 임계값** — 0.50 / 0.85 는 API 기본값에서 시작한 숫자다. 근거가 아직 얇다
- **사용자 편집 저장** — AI 원본과 사용자 수정본을 **둘 다** 남기기로 했다.
  모델을 고칠 때 「사람이 무엇을 바꿨나」가 가장 값진 재료다
- **임베딩 검색** — 닫힌 태그로는 「노을 지는 바다」를 못 담는다. 별도 과제
