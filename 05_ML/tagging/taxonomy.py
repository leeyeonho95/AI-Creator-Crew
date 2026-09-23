# -*- coding: utf-8 -*-
"""태그 체계 — **하나뿐인 정본**.

서버도, 평가 스크립트도, 학습 코드도 전부 여기를 읽는다.
두 곳에 적으면 한쪽만 고쳤을 때 조용히 어긋난다.

축이 셋이고 **용도가 서로 다르다.** 이 차이가 편집 권한과 개수 상한을 정한다.

    style    월드컵 매칭 기준.  1개.  자동만 — 사용자가 못 고친다
    subject  추천 전용.        5개.  자동 + 사용자 수정
    mood     추천 전용.        2개.  **보류** — 검증 전까지 어휘를 비워 둔다

style 을 못 고치게 하는 이유: 매칭 기준이라 **상대가 약한 칸으로 옮길 수 있다.**
subject 는 추천 전용이라 고쳐도 추천만 달라진다.
"""
from typing import Dict, List, NamedTuple


class Entry(NamedTuple):
    code: str
    ko: str                 # 화면에 보이는 이름
    prompts: List[str]      # CLIP 에 넣을 영어 문장. 여럿을 평균 낸다
    parent: str = ""        # 하위 태그면 상위 코드. 코드 접두사로도 알 수 있다


class Axis(NamedTuple):
    name: str
    ko: str
    purpose: str            # matching | recommend
    editable: bool          # 사용자가 고칠 수 있나
    max_tags: int
    min_tags: int           # 최소 몇 개는 있어야 하나
    min_confidence: float
    entries: List[Entry]


# ── 화풍 ─────────────────────────────────────────────────────
# **팀이 확정한 체계다.** 코드와 순서를 임의로 바꾸지 않는다.
# 월드컵이 이 값으로 짝을 짓는다 — 표기가 흔들리면 겨룰 상대가 사라진다.
#
# 문장을 여러 개 두는 건 CLIP 의 통상 수법이다. 한 문장은 표현에 휘둘린다.
STYLE = [
    # 실측 메모 (48장) — realistic/photorealistic 을 빼봤더니 66% -> 50% 로 떨어졌다.
    # 그 낱말이 3D 렌더 그림도 끌어오지만 **진짜 사진을 잡는 힘이 더 컸다.**
    # candid/documentary 는 「상황」을 가리키지 「매체」를 가리키지 않아
    # 스튜디오 인물 사진이 빠져나갔다. 그래서 되돌리고 사진 어휘만 하나 보탠다.
    Entry("style-1", "사실적", [
        "a realistic photograph", "a photorealistic image",
        "a photograph taken with a real camera"]),
    Entry("style-2", "일러스트", [
        "a detailed digital painting by an illustrator", "western concept art illustration",
        "a hand-painted book cover artwork"]),
    Entry("style-3", "애니메이션풍", [
        "an anime style illustration", "a japanese anime artwork", "a cartoon animation still"]),
    Entry("style-4", "3D 렌더", [
        "a 3d model rendered in blender with smooth surfaces",
        "a cgi render with raytraced reflections",
        "a computer generated 3d scene with plastic materials"]),
    Entry("style-5", "수채·회화", [
        "a watercolor painting", "an oil painting", "a traditional painting on canvas"]),
    Entry("style-6", "미니멀·그래픽", [
        "a minimalist flat vector poster with solid colors",
        "a simple graphic design with geometric shapes on a plain background",
        "flat illustration with no shading or texture"]),
    # 픽셀 아트는 시각적으로 압도적으로 구별된다 — 네모 픽셀이 눈에 보인다.
    # 매체·기법이라 이 축의 결에도 맞는다. 번호는 **9 부터 이어 붙인다** (아래 참고).
    Entry("style-9", "픽셀 아트", [
        "pixel art",
        "an image made of large visible square pixels",
        "8-bit retro video game graphics"]),

    # ⚠️ style-7(사이버·SF) · style-8(빈티지·레트로)을 뺐다 (2026-09-17).
    #
    # 실제 이미지에서 안 갈린다는 지적이 있었다. 생성 표본 48장으로는 각각 100%/83% 가
    # 나왔지만 **그 표본이 너무 극단적이었다** — "neon-lit dystopian future, chrome and
    # holograms" 로 주문한 그림은 누가 봐도 사이버펑크다. 실제 업로드는 그렇지 않다.
    #
    # 더 근본적으로는 **축이 섞여 있었다.**
    #   사실적·일러스트·애니·3D·수채회화·미니멀  매체와 기법
    #   사이버·SF                             장르 (네온 도시·로봇 = 주제)
    #   빈티지·레트로                          색감 (바랜 색 = 분위기)
    # 화풍 축이 「어떻게 그렸나」로 일관되면 사람도 모델도 가르기 쉬워진다.
    #
    # 뺀 둘의 행선지(주제 축 / 분위기 축)는 아직 미정이다.
    # 코드는 재사용하지 않는다 — 옛 데이터에 style-7 이 남아 있을 수 있다.
]

# ── 객체·용도 ────────────────────────────────────────────────
# 「무엇이 찍혔나」가 아니라 **「무엇을 만들려 했나」**로 나눴다.
# 제품 사진과 굿즈는 둘 다 사물이지만 만드는 사람이 다르다 — 추천에는 그게 중요하다.
#
# 화풍과 **겹치지 않게** 고른 것이 핵심이다. 「일러스트」·「웹툰·애니」 같은 항목을
# 여기에 두면 화풍이 하는 일을 한 번 더 해서 추천이 같은 정보로 쏠린다.
SUBJECT = [
    # ⚠️ 주제 문장에는 **매체 어휘(photo, photography)를 쓰지 않는다.**
    #    넣으면 사진 쪽으로 쏠려서 그림으로 그린 음식·풍경이 제 칸을 못 찾는다.
    #    화풍은 화풍 축이 판단한다. 여기서 또 세면 안 된다. (코칭 D16 과 같은 문제)
    Entry("subject-1", "인물·프로필", [
        "a portrait of a person", "a human face", "a picture of someone"]),
    # 실측 메모 — "a fictional character" 가 「그려진 것」을 뜻해버려서
    # 그림 계열 화풍(일러스트·애니)의 고양이·인물이 전부 이리로 왔다.
    # **화풍이 주제 판정을 오염시킨 것**이다. 「가상의 존재」를 가리키게 좁힌다.
    Entry("subject-2", "캐릭터·크리처", [
        "a fictional humanoid character with a name and personality",
        "a mythical creature such as a dragon or a monster",
        "a video game or comic book character design"]),
    Entry("subject-3", "패션·뷰티", [
        "fashion clothing and style", "makeup and cosmetics",
        "a model wearing an outfit"]),
    Entry("subject-4", "동물", [
        "an animal", "a pet dog or a cat", "a wild animal"]),
    Entry("subject-5", "여행·풍경", [
        "a landscape", "a scenic outdoor view", "mountains, sea or nature"]),
    Entry("subject-6", "건축·인테리어", [
        "a building exterior", "an interior room", "architecture"]),
    Entry("subject-7", "음식·F&B", [
        "food", "a dish of food on a plate", "fruit, vegetables or a meal"]),
    Entry("subject-8", "제품·커머스", [
        "a product for sale", "a commercial product shot", "an advertisement"]),
    # 실측 메모 — "a texture or background" 가 너무 물렀다. 거의 모든 그림에
    # 배경과 질감이 있어서 **아무거나 받는 칸**이 됐다(오답 12장 중 6장).
    # 「주체가 없다」를 문장에 명시한다.
    Entry("subject-9", "그 외·추상", [
        "an abstract geometric pattern with no recognizable subject",
        "a purely decorative texture with nothing depicted",
        "a non-representational artwork of shapes and colors"]),
]

# ── 분위기 ───────────────────────────────────────────────────
# 형용사를 모으지 않고 **두 축의 칸을 채웠다** — 좋음↔무거움 / 가라앉음↔들뜸.
# 모으기 시작하면 비슷한 게 섞이고 빈 구석이 생긴다.
#
#            가라앉음        중간        들뜸
#   좋음      평온·잔잔     따뜻·다정    활기·경쾌
#   중립      몽환·신비                 웅장·장엄
#   무거움    쓸쓸·적막                 긴장·불안
#
# mood-8·9 는 **화풍에서 옮겨 온 것**이다 (2026-09-17). 실제 이미지에서
# 다른 화풍과 안 갈렸는데, 그건 매체·기법이 아니라 색감·세계관이어서였다.
# 추천 축으로 오니 제자리를 찾았다 — 취향이 뚜렷이 갈리는 분야다.
#
# ⚠️ 셋 중 판정이 가장 안 미덥다. 모델이 **밝기를 분위기로 착각**할 수 있다
#    (어두운 사진 = 쓸쓸함?). 추천 전용이고 사용자가 고칠 수 있어 대가는 작다.
#
# 색온도(따뜻한 색/차가운 색)와 밝기는 일부러 뺐다 — 그건 분위기가 아니라
# 화풍이 이미 결정하는 것이라 두 축에서 같은 정보를 두 번 세게 된다.
MOOD = [
    Entry("mood-1", "평온·잔잔", [
        "a calm and peaceful mood", "quiet and tranquil", "serene and still"]),
    Entry("mood-2", "따뜻·다정", [
        "a warm and tender mood", "cozy and affectionate", "gentle and heartwarming"]),
    Entry("mood-3", "활기·경쾌", [
        "a lively and cheerful mood", "energetic and playful", "bright and upbeat"]),
    Entry("mood-4", "웅장·장엄", [
        "an epic and majestic mood", "grand and awe-inspiring", "monumental in scale"]),
    Entry("mood-5", "몽환·신비", [
        "a dreamy and mysterious mood", "surreal and ethereal",
        "enigmatic and otherworldly"]),
    # lonely·desolate 만 두면 **사람 없는 쓸쓸함**에 치우친다.
    # moody 는 「어둡고 무거운」 쪽이라 그 빈자리를 메운다.
    Entry("mood-6", "쓸쓸·적막", [
        "a lonely and melancholic mood", "moody and somber",
        "desolate and quietly sad"]),
    Entry("mood-7", "긴장·불안", [
        "a tense and uneasy mood", "ominous and threatening", "anxious and unsettling"]),
    Entry("mood-8", "빈티지·레트로", [
        "a vintage nostalgic retro mood",
        "faded aged colors from decades ago",
        # 소재 단서("old-fashioned clothing and objects")를 넣어봤더니
        # 66% -> 50% 로 떨어졌다. 되돌린다 — 빈티지는 색감이 본질이라
        # 소재를 가리키면 오히려 「옛 물건이 있는 현대 사진」까지 끌어온다
        "an old-fashioned bygone era feel"]),
    Entry("mood-9", "사이버·미래적", [
        "a cyberpunk futuristic mood",
        "a neon-lit high tech atmosphere",
        "futuristic sci-fi gear, cybernetics and high tech equipment"]),
]

# ── 주제의 하위 태그 ─────────────────────────────────────────
# **검색을 위해서다.** 사람은 「인물」이라고 치지 않고 「여자」라고 친다.
#
# 다만 닫힌 집합으로는 검색어를 다 못 담는다 — 「노을 지는 바다」·「파란 드레스」는
# 아무리 늘려도 안 걸린다. 그건 **임베딩 검색**이 풀 문제이고(별도 과제),
# 여기 하위 태그는 **자주 쓰는 말과 필터 칩**까지만 맡는다.
#
# 코드에 계층을 담는다 — subject-1-1 의 상위는 접두사로 알 수 있어
# BE 가 「인물 전체」를 고를 때 따로 조인할 필요가 없다.
#
# 상위 1등에 대해서만 하위를 판정한다. 실측에서 1등이 압도적이라
# (2·3등이 대부분 0.2 미만) 셋 다 파면 소음만 는다.
SUBJECT_SUB = [
    # 인물 — 성별과 나이. 검색에서 가장 많이 쓰인다
    Entry("subject-1-1", "여자", ["a woman", "a female person"], "subject-1"),
    Entry("subject-1-2", "남자", ["a man", "a male person"], "subject-1"),
    Entry("subject-1-3", "노인", ["an elderly person", "an old man or woman"], "subject-1"),
    Entry("subject-1-4", "어린이", ["a child", "a young kid"], "subject-1"),
    Entry("subject-1-5", "아기", ["a baby", "an infant"], "subject-1"),

    # 캐릭터 — 스튜디오 이름은 **상표**라 「~풍」으로 적는다.
    # 출처가 아니라 닮은 결을 가리킨다는 뜻이고, 사용자가 실제로 그렇게 검색한다.
    Entry("subject-2-1", "지브리풍", [
        "a Studio Ghibli style character", "a soft hand-painted anime character"], "subject-2"),
    Entry("subject-2-2", "디즈니풍", [
        "a Disney style character", "a classic western animation character"], "subject-2"),
    Entry("subject-2-3", "픽사풍", [
        "a Pixar style 3d character", "a rounded 3d animated character"], "subject-2"),
    Entry("subject-2-4", "판타지 생물", [
        "a dragon or a mythical beast", "a fantasy monster creature"], "subject-2"),
    Entry("subject-2-5", "로봇·메카", [
        "a robot or a mecha", "a humanoid machine"], "subject-2"),

    # 동물 — 검색에서 실제로 쓰이는 이름으로 넓혔다.
    #
    # 「그 외」 칸(subject-4-13)의 문장은 **구체적인 동물 이름**으로 썼다.
    # 「기타 야생동물」처럼 추상적으로 쓰면 CLIP 이 뜻을 못 잡고 아무거나 빨아들인다 —
    # 주제 축의 「그 외·추상」이 그래서 오답 12장 중 6장을 가져갔었다.
    Entry("subject-4-1", "강아지", ["a dog", "a puppy"], "subject-4"),
    Entry("subject-4-2", "고양이", ["a cat", "a kitten"], "subject-4"),
    Entry("subject-4-3", "토끼", ["a rabbit", "a bunny"], "subject-4"),
    Entry("subject-4-4", "새", ["a bird", "a parrot or an owl"], "subject-4"),
    Entry("subject-4-5", "말", ["a horse", "a galloping horse"], "subject-4"),
    Entry("subject-4-6", "여우", ["a fox"], "subject-4"),
    Entry("subject-4-7", "늑대", ["a wolf"], "subject-4"),
    Entry("subject-4-8", "곰", ["a bear", "a grizzly bear"], "subject-4"),
    Entry("subject-4-9", "판다", ["a panda", "a giant panda bear"], "subject-4"),
    Entry("subject-4-10", "사자·호랑이", ["a lion", "a tiger", "a big cat predator"], "subject-4"),
    Entry("subject-4-11", "물고기·바다생물", [
        "a fish", "an underwater sea creature", "a whale or a dolphin"], "subject-4"),
    Entry("subject-4-12", "곤충·나비", ["a butterfly", "an insect", "a bee or a beetle"], "subject-4"),
    Entry("subject-4-13", "그 외 동물", [
        "an elephant, a giraffe or a zebra", "a deer, a sheep or a cow",
        "a monkey, a penguin or a turtle"], "subject-4"),
]

# 상위 코드 -> 하위 목록
SUB_OF: Dict[str, List[Entry]] = {}
for _e in SUBJECT_SUB:
    SUB_OF.setdefault(_e.parent, []).append(_e)

# 하위는 최대 2개. 상위(2개)와 따로 센다
MAX_SUB_TAGS = 2

# 자유 태그(사전 밖) 상한. 코드가 없어 필터·매칭에는 못 쓰고 **검색에만** 쓰므로
# 닫힌 축보다 넉넉하다 — 「삼색 고양이」·「창가」처럼 우리가 못 짜낸 말이 여기 담긴다.
# 그래도 상한은 둔다. VLM 에게 「많이 써라」만 하면 안 보이는 것까지 지어낸다
MAX_FREE_TAGS = 7

AXES: Dict[str, Axis] = {
    "style": Axis("style", "화풍", "matching", editable=False,
                  max_tags=1, min_tags=1, min_confidence=0.0, entries=STYLE),
    # 추천 축은 **상위 N개를 그대로 보낸다.** 하한을 0 으로 둔 이유 —
    # 추천은 태그를 가중치로 섞어 쓰므로 약한 신호도 쓸모가 있고,
    # 하한에 걸려 한 개만 오면 「이 그림에 다른 후보가 뭐였나」를 알 수 없다.
    # 매칭(화풍)은 반대다 — 틀린 태그 하나가 엉뚱한 대진을 만든다.
    # 상위 2개다 (2026-09-17 에 3 -> 2). 실측에서 1등이 압도적이고 3등은 거의
    # 0.05 미만이라 **셋째 칸은 소음**이었다. 대신 하위 2개와 자유 태그가
    # 그 자리를 구체적인 말로 채운다 — 검색에 쓸모 있는 건 그쪽이다
    "subject": Axis("subject", "주제", "recommend", editable=True,
                    max_tags=2, min_tags=0, min_confidence=0.0, entries=SUBJECT),
    "mood": Axis("mood", "분위기", "recommend", editable=True,
                 max_tags=2, min_tags=0, min_confidence=0.0, entries=MOOD),
}

# 축 이름은 **고정 목록**이다. 늘리려면 여기와 스펙 문서를 같이 고친다.
# BE 가 키를 하드코딩한 자리에서 조용히 깨지는 걸 막는다.
AXIS_ORDER = ("style", "subject", "mood")

# 화풍은 최소 1개가 **반드시** 있어야 한다. 비면 월드컵에서 겨룰 상대가 없다.
# 그래서 min_confidence 가 0 이다 — 확신이 낮아도 가장 가까운 하나는 보낸다.

# ── 유해 ─────────────────────────────────────────────────────
# 태그와 **같은 목록에 넣지 않는다.** 섞으면
#   - ArtworkTag 에 「선정성」이 들어가 그 태그로 월드컵이 돌고
#   - 사용자 편집 화면에 딸려 나와 지워진다
#
# 판별은 외부 API(AWS Rekognition)에 맡긴다. 직접 학습하지 않는다 —
# 틀렸을 때 대가가 큰 영역이라 검증된 걸 쓰는 쪽이 맞다.
MOD_CATEGORIES = ("sexual", "violence")
MOD_KO = {"sexual": "선정성", "violence": "유해성"}

# 3단계다. **1차로 모델이 거르고 2차로 관리자가 확인하는** 구조라
# review 가 핵심 상태다 — 애매한 건 차단도 통과도 아닌 검토 대기로 보낸다.
#
#   ~0.50   allow    통과
#   0.50~   review   공개 보류. 관리자 확인 대기
#   0.85~   block    즉시 차단
#
# 임계값은 **아직 근거가 없다.** 유해 판별에 힘을 빼기로 해서 API 기본값에서 시작한다.
# 관리자 검토 기록이 쌓이면 그걸로 조정한다 — 어느 쪽으로 자주 뒤집히는지가 답이다.
MOD_REVIEW_THRESHOLD = 0.50
MOD_BLOCK_THRESHOLD = 0.85


def vocabulary() -> dict:
    """BE 가 Tag 테이블을 채우고 편집 화면을 그릴 때 쓰는 전부."""
    return {
        "version": "0.2",
        "axes": [
            {
                "name": ax.name, "ko": ax.ko, "purpose": ax.purpose,
                "editable": ax.editable, "max_tags": ax.max_tags,
                "min_tags": ax.min_tags, "min_confidence": ax.min_confidence,
                # 하위를 같이 실어 보낸다 — BE 가 Tag 테이블을 한 번에 채우고
                # FE 가 필터 칩(「인물」 누르면 여자·남자·…)을 그릴 수 있다
                # 자식에도 "sub": [] 를 넣는다. **비어 있어도 키는 있어야 한다.**
                # BE 의 AiVocabularySyncService 는 모든 항목에 sub 가 있는지 보고,
                # 없으면 "sub list must be present" 로 동기화 전체를 중단한다.
                # 2026-09-21 dev 에서 그 때문에 subject·mood 가 Tag 표에 한 줄도
                # 못 들어갔고, 분석은 200 을 받고도 "unknown AI tag: subject-6" 로
                # 전부 실패했다. style 축은 자식이 없어 증상이 안 보였다.
                "entries": [{"code": e.code, "ko": e.ko, "order": i,
                             "sub": [{"code": c.code, "ko": c.ko, "order": j, "sub": []}
                                     for j, c in enumerate(SUB_OF.get(e.code, []))]}
                            for i, e in enumerate(ax.entries)],
            }
            for ax in (AXES[n] for n in AXIS_ORDER)
        ],
        "max_sub_tags": MAX_SUB_TAGS,
        "max_free_tags": MAX_FREE_TAGS,
        "moderation": {
            "categories": [{"code": c, "ko": MOD_KO[c]} for c in MOD_CATEGORIES],
            "decisions": ["allow", "review", "block"],
            "review_threshold": MOD_REVIEW_THRESHOLD,
            "block_threshold": MOD_BLOCK_THRESHOLD,
            "editable": False, "public": False,
        },
    }
