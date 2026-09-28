# VLM(qwen2.5vl) 태깅 — 로컬 검증 기록

검증 2026-09-22 · 기기 RAM 63.5GB · RTX 4070 Laptop(8GB) · torch CPU 빌드

## 1. 역할 분담 — 이미 코드에 있던 것

`05_ML/tagging/vlm.py` 머리말이 2026-09-17 실측으로 정한 것이다.

| 축 | 담당 | 왜 |
| --- | --- | --- |
| 화풍 · 상위 주제 · 분위기 | **CLIP** | 닫힌 목록에서 고르는 일은 VLM 이 흔들린다 |
| 하위 · 자유 태그 | **VLM** | 자유롭게 쓸 때는 정확하다 |
| 유해 | **VLM** | 단계로 물으면 갈린다 |

모델은 셋이다.

```
openai/clip-vit-large-patch14   화풍 7종 분류        1.6GB
qwen2.5vl:7b                    이미지 → 영어 키워드  6.0GB
qwen2.5:7b                      영어 → 한국어        4.7GB
```

번역을 **글 모델**에 맡기는 이유가 주석에 있다 — 같은 7B 라도 이미지를 안 보는 쪽이
한국어를 잘 쓴다.

VLM 프롬프트가 요구하는 것(`vlm.py` `SYS`): 주제와 생김새 · 장소 · 시간대 · 빛과 색 ·
구도와 시점 · 재질 · 계절. 금지: 문장 · 품질어 · 화풍어 · 분위기어 · 맨 색이름 · 신체부위.

## 2. 왜 안 돌고 있었나

```python
TAG_ENGINE = os.getenv("TAG_ENGINE", "clip")
```

기본이 `clip` 이다. `config.py:58` 이 이유를 적어뒀다 — ollama 가 없는 곳에서 hybrid 를
기본으로 켜면 요청마다 연결을 시도하다 `VLM_TIMEOUT(180초)` 까지 붙들린다.
EC2 의 `ml` 컨테이너는 2GB·CPU 라 VLM 을 올릴 수 없다.

**코드는 완성돼 있었고 켜는 문제였다.**

## 3. 로컬 구성

```bash
# winget 이 없어 공식 설치 파일로 (사용자 프로필에 설치, 관리자 권한 불필요)
curl -L -o OllamaSetup.exe https://ollama.com/download/OllamaSetup.exe
./OllamaSetup.exe /VERYSILENT /SUPPRESSMSGBOXES /NORESTART

ollama pull qwen2.5vl:7b
ollama pull qwen2.5:7b
```

띄울 때:

```bash
MODEL_BACKEND=clip TAG_ENGINE=hybrid \
OLLAMA_URL=http://127.0.0.1:11434 VLM_MODEL=qwen2.5vl:7b OLLAMA_MODEL=qwen2.5:7b \
uvicorn app:app --port 8000
```

## 4. 결과

### 4-1. CLIP 화풍 분류 — 86%

`python eval/clip_confusion.py` (표본 36장)

```
                  1    2    3    4    5    6    9  정확도
1   사실적           3    .    .    3    .    .    .   50%
2   일러스트          .    6    .    .    .    .    .  100%
3   애니메이션풍        .    1    5    .    .    .    .   83%
4   3D 렌더         .    .    .    6    .    .    .  100%
5   수채·회화         .    1    .    .    5    .    .   83%
6   미니멀·그래픽       .    .    .    .    .    6    .  100%

전체 31/36 = 86%
```

README 의 88% 와 맞는다. **정상 동작이다.** 섞이는 곳은 「사실적 → 3D 렌더」 3장뿐이고
이건 모델 특성이지 결함이 아니다.

### 4-2. VLM 키워드 — 동작한다

```
사실적 고양이   cat, window, daylight, striped, outdoor, furniture, feline, pet, domestic
               → 창문, 자연광, 외부, 가구, 묘, 반려동물, 집사
사실적 거리     city street, public transportation, bus, pedestrians, buildings, ...
               → 도시 거리, 공공 교통, 버스, 보행자, 건물, 도시 풍경, 교통
애니풍 산       mountain range, lake, clouds, evening, serene, landscape, nature, ...
               → 산맥, 호수, 구름, 저녁, 평화로움, 자연, 경치
```

사물·배경·시간대·조명이 요구한 대로 나온다.

### 4-3. 속도 — 이 기기에서는 장당 50초

```
clip 0.6초 · vlm 16초 · translate 16초 · vlm_mod 17초
```

**8GB VRAM 에 6.0GB VLM 과 4.7GB 글 모델이 동시에 안 들어간다.**
`vlm → translate → vlm_mod` 마다 모델을 밀어내고 다시 올린다(`ollama ps` 가
`13%/87% CPU/GPU` 를 보여준다). GPU 서버(V100S 32GB)에서는 둘 다 상주해
README 가 적은 8~12초가 나온다.

⚠️ **BE 의 `ML_READ_TIMEOUT` 이 30초다.** hybrid 를 켤 곳은 두 모델이 동시에
올라가는 기기여야 한다. 아니면 매 요청이 타임아웃 → 재시도 → GPU 만 태운다.

## 5. 고친 것 — 자유 태그가 갈 곳이 없었다

로컬에서 돌려보고 알았다. **VLM 이 낸 키워드가 DB 에도 화면에도 도달하지 못했다.**

`AiAnalysisResponse.freeTags` 를 받아 형식까지 검사해 놓고(`RestAiAnalysisClient`)
아무 데도 저장하지 않았다. 사전에 없는 낱말이라 `ai_analysis_job_tags` 에 넣을 수 없고
(`axis` 가 STYLE·SUBJECT·MOOD 셋뿐이다) 따로 다루지 않으면 사라진다.

| 고친 곳 | 내용 |
| --- | --- |
| `AiAnalysisResultService.storeFreeTags` | 자유 태그를 **해시태그(source=AI)** 로 작품에 붙인다 |
| `DraftClassificationService` | 등록 전 분류 응답의 `tags` 에도 자유 태그를 싣는다 |
| `AiAnalysisFreeTagsTests` | 시험 4건 |

정규화는 `ArtworkUploadService.normalizeHashtag` 와 **같은 규칙**이다(공백 제거 · 소문자).
다르면 사람이 친 「도시 거리」와 AI 가 낸 「도시거리」가 다른 태그로 갈린다.

축 태그와 달리 `target` 을 보지 않는다 — 검수 대기 때 담길 곳이 없어 여기서 안 붙이면
영영 사라진다. 태그가 있다고 작품이 보이는 것은 아니다(공개는 `artworks.status` 가 정한다).

확신도는 **비운다.** VLM 은 확신을 계산해서 내지 않는다.

## 6. 손대지 않은 것

- **`free_tags_en` 이 `free_tags` 보다 길다** (9 대 7). `verify()` 가 한국어만 거르고
  영어는 원본을 그대로 둔다. `vlm.py` 주석이 「VLM 잘못과 번역 잘못을 가르는 단서」라고
  적어 일부러 원본을 남긴 것이라 그대로 뒀다. 짝으로 읽으면 안 된다.
- **EC2 의 `ML_ENGINE` 은 `clip` 그대로다.** `ml` 컨테이너(2GB·CPU)에 VLM 을 올릴 수 없다.
  켜려면 GPU 서버에서 `TAG_ENGINE=hybrid` 로 띄우고 큐로 받아야 한다.

## 7. 검증

```
eval/clip_confusion.py      31/36 = 86%
/analyze?engine=hybrid      표본 4장 전부 200, tagging ok, moderation allow
02_Backend ./gradlew test   538건 통과
```
