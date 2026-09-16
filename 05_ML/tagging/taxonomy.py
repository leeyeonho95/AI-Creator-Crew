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
    Entry("style-7", "사이버·SF", [
        "a cyberpunk artwork", "a science fiction concept art", "a futuristic neon scene"]),
    Entry("style-8", "빈티지·레트로", [
        "a faded vintage photograph with film grain",
        "an old analog photo from decades ago with washed out colors",
        "a nostalgic retro image with aged paper texture"]),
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
    Entry("subject-4", "반려동물·생물", [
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
# **보류.** 셋 중 판정이 가장 안 미덥다 — 보는 사람마다 다르고,
# 모델이 **밝기를 분위기로 착각**할 위험이 크다(어두운 사진 = 쓸쓸함?).
#
# 화풍 정확도를 먼저 올리기로 해서 어휘를 비워 둔다. 자리만 남긴다.
# 넣을 때는 감정을 두 축(좋음↔무거움, 가라앉음↔들뜸)에 놓고 칸을 채운다 —
# 형용사를 모으면 비슷한 게 섞이고 빈 구석이 생긴다.
MOOD: List[Entry] = []

AXES: Dict[str, Axis] = {
    "style": Axis("style", "화풍", "matching", editable=False,
                  max_tags=1, min_tags=1, min_confidence=0.0, entries=STYLE),
    "subject": Axis("subject", "주제", "recommend", editable=True,
                    max_tags=5, min_tags=0, min_confidence=0.25, entries=SUBJECT),
    "mood": Axis("mood", "분위기", "recommend", editable=True,
                 max_tags=2, min_tags=0, min_confidence=0.30, entries=MOOD),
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
                "entries": [{"code": e.code, "ko": e.ko, "order": i}
                            for i, e in enumerate(ax.entries)],
            }
            for ax in (AXES[n] for n in AXIS_ORDER)
        ],
        "moderation": {
            "categories": [{"code": c, "ko": MOD_KO[c]} for c in MOD_CATEGORIES],
            "decisions": ["allow", "review", "block"],
            "review_threshold": MOD_REVIEW_THRESHOLD,
            "block_threshold": MOD_BLOCK_THRESHOLD,
            "editable": False, "public": False,
        },
    }
