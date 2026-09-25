# -*- coding: utf-8 -*-
"""AI 가이드 — 기준과 표현. **이 파일이 정본이다.**

처음에는 프로토타입(`kca/prototype-ai-coaching.html`)에서 `tools/port_coaching.py`
로 옮겨온 자동 생성물이었고, 머리에 「직접 고치지 마라」가 붙어 있었다.
**2026-09-21 에 그 관계를 끊었다.**

끊은 이유 — 사전이 서버에서 진화하기 시작했다. 화면을 보면서 화풍을 17→9,
조명을 11→9 로 줄였고 라벨도 고쳤다. 프로토타입은 이식이 끝난 시점에 멈춘
물건이라, 두 벌을 맞춰 두려면 같은 결정을 두 번 적어야 한다.

`tools/port_coaching.py` 는 **1회성 이식 도구였고 역할이 끝났다.**
다시 돌리면 오늘 이후의 결정이 전부 되돌아간다.

기준 16개 · 카테고리 5개

용어
    기준(axis)   되물을 항목. lighting, mood 처럼
    표현(entry)  그 기준의 선택지. {ko, term, clause, verified, categories}
    clause       서술형 문장에 들어갈 영어 구절
    verified     공식 문서나 우리 실측으로 확인된 것. 배지로 보여준다
    categories   그 표현이 맞는 주제. 없으면 전부
"""

CATEGORIES = {
    "person": "인물",
    "animal": "동물",
    "object": "사물",
    "landscape": "풍경",
    "architecture": "건축"
}

AXIS_KO = {
    "subject": "주제",
    "style": "화풍",
    "lighting": "조명",
    "environment": "배경",
    # 둘 다 「구도 · 」로 시작하던 것을 바꿨다 (2026-09-21).
    # **서로 다른 축인데 같은 걸 두 번 묻는 것처럼 보였다** — 한 턴에 나란히
    # 놓이면 더 그랬다. 앵글은 카메라 높이, 샷은 피사체가 화면을 채우는 정도다.
    # 「올려다본 클로즈업」과 「올려다본 아주 넓게」는 완전히 다른 그림이다.
    "composition_angle": "보는 높이",
    "composition_shot": "보는 거리",
    "mood": "색 · 분위기",
    "time_of_day": "시간대",
    "expression": "표정",
    "pose": "자세 · 동작",
    "outfit": "의상",
    "material": "재질",
    # 「개수」였을 때 사용자가 **주변 인물 수**로 읽었다. 이름에서부터 가른다
    "count": "주인공 수",
    "crowd": "주변 사람",
    "weather": "날씨",
    "season": "계절",
    "arch_style": "양식"
}

# 되묻기 항목. priority 가 낮을수록 먼저 묻는다.
# categories 가 있으면 그 주제에서만 묻는다.
QUESTIONS = {
    "style": {
        "priority": 0,
        "group": 1,
        "q0": "어떤 그림체로 만들까요?",
        "q1": "화풍을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "사진인지 그림인지에 따라 나머지 선택의 뜻이 달라집니다"
    },
    "lighting": {
        "priority": 1,
        "group": 1,
        "q0": "빛은 어떤 느낌인가요?",
        "q1": "빛을 더 구체적으로 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "공식 가이드 네 곳이 모두 조명을 별도 항목으로 둡니다"
    },
    "environment": {
        "priority": 2,
        "group": 1,
        "q0": "어디에서 본 장면인가요?",
        "q1": "배경을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "비워두면 모델이 임의로 채워서 산만해져요"
    },
    "composition_angle": {
        "priority": 3,
        "group": 2,
        "q0": "어느 높이에서 본 장면인가요?",
        "q1": "각도를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "안 적으면 대체로 눈높이로 수렴합니다"
    },
    "composition_shot": {
        "priority": 4,
        "group": 2,
        "q0": "얼마나 가까이서 본 장면인가요?",
        "q1": "거리를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "피사체가 화면에서 차지하는 크기가 정해집니다"
    },
    "mood": {
        "priority": 5,
        "group": 3,
        "q0": "어떤 색감과 기분인가요?",
        "q1": "분위기를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "비워두면 모델 기본값이 나옵니다"
    },
    "time_of_day": {
        "priority": 6,
        "group": 3,
        "q0": "시간대는 언제인가요?",
        "q1": "시간대를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "빛의 색과 방향이 함께 달라집니다"
    },
    "expression": {
        "priority": 2,
        "group": 1,
        "q0": "어떤 표정인가요?",
        "q1": "표정을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "인물 이미지에서 가장 크게 바뀌는 부분입니다",
        "categories": [
            "person"
        ]
    },
    "pose": {
        "priority": 3,
        "group": 1,
        "q0": "어떤 자세나 동작인가요?",
        "q1": "자세를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "비워두면 정면으로 서 있는 모습에 수렴합니다",
        "categories": [
            "person",
            "animal"
        ]
    },
    "material": {
        "priority": 3,
        "group": 1,
        "q0": "무엇으로 만들어졌나요?",
        "q1": "재질을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "재질이 사물의 인상을 거의 결정합니다",
        "categories": [
            "object",
            "animal",
            "architecture"
        ]
    },
    "arch_style": {
        "priority": 4,
        "group": 1,
        "q0": "어떤 양식인가요?",
        "q1": "양식을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "건축은 양식이 형태를 규정합니다",
        "categories": [
            "architecture"
        ]
    },
    # ⚠️ **「주인공이」를 빼면 안 된다.** 그냥 「몇 개가 보이나요?」였을 때
    #    「병원에서 주사 맞는 아이」에 「여럿」을 고른 사용자가 **주변에 사람이
    #    여럿 있기를** 뜻했는데, 이 축은 주어를 복수로 바꿔서 **주사 맞는 아이가
    #    여럿**인 그림이 나왔다 (2026-09-26). 주변은 `crowd` 가 맡는다.
    #
    # 셈씨(명·마리·개)를 쓰지 않는다 — 이 축은 동물·사물에도 걸린다.
    "count": {
        "priority": 5,
        "group": 2,
        "q0": "주인공이 몇이나 나오나요?",
        "q1": "주인공 수를 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "하나둘은 잘 맞지만 여럿은 대략적으로 나옵니다",
        "categories": [
            "person",
            "animal",
            "object"
        ]
    },
    # 주인공이 **아닌** 사람들. `count` 와 짝이지만 건드리는 곳이 다르다 —
    # `count` 는 주어 자체를 복수로 바꾸고, 여기는 장소 문장에 한 구절을 더한다.
    #
    # 풍경·건축에는 안 건다. 거기엔 주인공이 없어서 「혼자」가
    # `A photograph of a mountain alone` 처럼 어색해진다.
    "crowd": {
        "priority": 6,
        "group": 2,
        "q0": "주인공 말고 주변에 사람이 있나요?",
        "q1": "주변 사람을 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "주변에 사람이 있는지가 장면의 느낌을 크게 바꿉니다",
        "categories": [
            "person",
            "animal",
            "object"
        ]
    },
    "outfit": {
        "priority": 7,
        "group": 3,
        "q0": "무엇을 입고 있나요?",
        "q1": "의상을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "인물의 맥락을 크게 바꿉니다",
        "categories": [
            "person"
        ]
    },
    "weather": {
        "priority": 6,
        "group": 3,
        "q0": "날씨는 어떤가요?",
        "q1": "날씨를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "풍경의 공기와 빛을 함께 바꿉니다",
        "categories": [
            "landscape",
            "architecture"
        ]
    },
    "season": {
        "priority": 7,
        "group": 3,
        "q0": "어느 계절인가요?",
        "q1": "계절을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
        "why": "색과 식생이 통째로 달라집니다",
        "categories": [
            "landscape"
        ]
    }
}

# 기준별 표현. **닫힌 집합이 아니다** — 사전에 없는 말도 영어면 살린다.
# 다만 verified 배지는 사전 안의 것에만 붙는다.
DICT = {
    "lighting": [
        {
            "ko": "네온 · 간판빛",
            "term": "neon signage glow",
            "clause": "lit by the glow of neon signage",
            "verified": True
        },
        {
            "ko": "역광",
            "term": "backlit",
            "clause": "backlit so the subject is rimmed with light",
            "verified": True
        },
        {
            "ko": "노을빛",
            "term": "golden hour",
            "clause": "bathed in golden hour light",
            "verified": True
        },
        {
            "ko": "푸른 새벽",
            "term": "blue hour",
            "clause": "in the blue light before dawn",
            "verified": True
        },
        {
            "ko": "부드러운 확산광",
            "term": "soft diffused light",
            "clause": "under soft diffused light",
            "verified": True
        },
        {
            "ko": "극적인 명암",
            "term": "dramatic lighting",
            "clause": "under dramatic, high-contrast lighting",
            "verified": True
        },
        {
            "ko": "빛줄기",
            "term": "volumetric light",
            "clause": "with visible shafts of light cutting through the air",
            "verified": True
        },
        # 렘브란트 조명 · 버터플라이 조명을 뺐다 (2026-09-21).
        #
        # 둘 다 **사람 얼굴의 음영 패턴**으로 정의된다 — 그늘진 뺨의 삼각형 빛,
        # 코 밑의 나비 그림자. 이름만 보고는 고를 수 없어서 보기 이미지가 필요한데,
        # 보기 이미지를 마스코트로 뽑으면 얼굴이 평평해 그 패턴이 아예 안 생긴다.
        # **설명할 수 없는 선택지는 고를 수 없는 선택지다.**
        #
        # 초보가 쓰는 화면이라는 점도 걸렸다. 조명 용어를 아는 사람만 고르는 항목이
        # 목록을 길게 만들어 나머지 선택지까지 눈에 안 들어오게 한다.
        {
            "ko": "하이키",
            "term": "high key",
            "clause": "in high key lighting",
            "verified": True,
            "categories": [
                "person"
            ]
        },
        {
            "ko": "로우키",
            "term": "low key",
            "clause": "in low key lighting",
            "verified": True,
            "categories": [
                "person"
            ]
        }
    ],
    "environment": [
        {
            "ko": "좁은 골목",
            "term": "narrow alley",
            "clause": "in a narrow alley",
            "verified": True
        },
        {
            "ko": "도시 거리",
            "term": "city street",
            "clause": "on a city street",
            "verified": True
        },
        {
            "ko": "숲",
            "term": "forest",
            "clause": "in a forest",
            "verified": True
        },
        {
            "ko": "들판",
            "term": "open field",
            "clause": "in an open field",
            "categories": [
                "landscape",
                "person",
                "animal"
            ]
        },
        {
            "ko": "해안",
            "term": "rocky coastline",
            "clause": "along a rocky coastline",
            "categories": [
                "landscape",
                "architecture"
            ]
        },
        {
            "ko": "실내 창가",
            "term": "sunlit room",
            "clause": "in a sunlit room by the window",
            "verified": True,
            "categories": [
                "person",
                "animal",
                "object"
            ]
        },
        {
            "ko": "배경 흐리게",
            "term": "blurred background",
            "clause": "against a blurred background",
            "verified": True,
            "categories": [
                "person",
                "animal",
                "object"
            ]
        },
        {
            "ko": "단색 배경",
            "term": "solid color backdrop",
            "clause": "against a solid color backdrop",
            "verified": True,
            "categories": [
                "person",
                "animal",
                "object"
            ]
        }
    ],
    "composition_angle": [
        {
            "ko": "아래에서 올려다봄",
            "term": "low angle",
            "clause": "seen from a low angle looking up",
            "verified": True
        },
        {
            "ko": "지면에 붙여서",
            "term": "ground level",
            "clause": "seen from ground level",
            "verified": True
        },
        {
            "ko": "눈높이",
            "term": "eye level",
            "clause": "seen at eye level",
            "verified": True
        },
        {
            "ko": "위에서 내려다봄",
            "term": "high angle",
            "clause": "seen from a high angle looking down",
            "verified": True
        },
        {
            "ko": "기울여서",
            "term": "dutch angle",
            "clause": "at a tilted dutch angle",
            "verified": True
        }
    ],
    "composition_shot": [
        {
            "ko": "아주 넓게",
            "term": "extreme wide shot",
            "clause": "in an extreme wide shot",
            "verified": True
        },
        {
            "ko": "넓게",
            "term": "wide shot",
            "clause": "in a wide shot",
            "verified": True
        },
        {
            "ko": "상반신",
            "term": "medium shot",
            "clause": "in a medium shot",
            "verified": True
        },
        {
            "ko": "얼굴 클로즈업",
            "term": "close-up",
            "clause": "in a close-up",
            "verified": True
        },
        {
            "ko": "접사",
            "term": "macro",
            "clause": "in extreme macro detail",
            "verified": True
        },
        {
            "ko": "거대해 보이게",
            "term": "towering",
            "clause": "towering over the frame",
            "verified": True
        },
        {
            "ko": "아주 작게",
            "term": "tiny",
            "clause": "tiny within a vast space",
            "verified": True
        }
    ],
    "mood": [
        {
            "ko": "차분한",
            "term": "muted",
            "clause": "in a muted palette",
            "verified": True
        },
        {
            "ko": "쨍하고 선명한",
            "term": "vibrant",
            "clause": "in vibrant colors",
            "verified": True
        },
        {
            "ko": "무겁고 음울한",
            "term": "moody",
            "clause": "with a moody atmosphere",
            "verified": True
        },
        {
            "ko": "흑백",
            "term": "black and white",
            "clause": "in black and white",
            "verified": True
        },
        {
            "ko": "향수 어린",
            "term": "nostalgic",
            "clause": "with a nostalgic feel",
            "verified": True
        }
    ],
    # 화풍은 **월드컵 매칭 단위**라 태깅 체계(`05_ML/tagging/taxonomy.py` 의
    # style-1~6 · style-9)와 대응이 맞아야 한다. 17개에서 9개로 줄이면서
    # 태깅 7칸이 전부 차도록 골랐다 (2026-09-21).
    #
    #   사실적 · 필름 사진 -> style-1     일러스트       -> style-2
    #   애니메이션 · 만화  -> style-3     3D 렌더        -> style-4
    #   수채화            -> style-5     미니멀 · 그래픽 -> style-6
    #   픽셀 아트          -> style-9
    #
    # 뺀 것 8개 — 사진(사실적인 사진과 겹침) · 영화 장면 · 유화 · 연필 스케치 ·
    # 펜 드로잉 · 애니메이션(2D) · 애니메이션(3D) · 콘셉트 아트.
    # **사용자가 구분 못 하는 것**이 섞여 있었다(「애니」/「애니메이션 (2D)」/「(3D)」).
    #
    # ⚠️ 「만화」와 「애니메이션」은 CLIP 에서 같은 칸(style-3)으로 떨어질 수 있다.
    #    그림은 다르게 나오므로 생성 쪽은 문제없고, 월드컵 매칭에서만 한 칸이 된다.
    "style": [
        {
            "ko": "사실적",
            "term": "photorealistic photograph",
            "clause": "A photorealistic photograph",
            "verified": True
        },
        {
            "ko": "필름 사진",
            "term": "35mm film photograph",
            "clause": "A 35mm film photograph",
            "verified": True
        },
        {
            "ko": "일러스트",
            "term": "illustration",
            "clause": "An illustration",
            "verified": True
        },
        {
            "ko": "애니메이션",
            "term": "anime illustration",
            "clause": "An anime illustration",
            "verified": True
        },
        {
            "ko": "만화",
            "term": "comic book illustration",
            "clause": "A comic book illustration",
            "verified": True
        },
        {
            "ko": "3D 렌더",
            "term": "3D render",
            "clause": "A 3D render",
            "verified": True
        },
        {
            "ko": "수채화",
            "term": "watercolor painting",
            "clause": "A watercolor painting",
            "verified": True
        },
        {
            # 이름을 태깅 style-6 과 같게 맞췄다(이전 「벡터 · 플랫」).
            # 대응이 눈에 보여야 어느 칸으로 갈지 헷갈리지 않는다
            "ko": "미니멀 · 그래픽",
            "term": "flat vector illustration",
            "clause": "A flat vector illustration",
            "verified": True
        },
        {
            "ko": "픽셀 아트",
            "term": "pixel art",
            "clause": "Pixel art",
            "verified": True
        }
    ],
    "expression": [
        {
            "ko": "웃는",
            "term": "smiling",
            "clause": "smiling",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "무표정",
            "term": "neutral expression",
            "clause": "with a neutral expression",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "진지한",
            "term": "serious",
            "clause": "with a serious look",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "놀란",
            "term": "surprised",
            "clause": "looking surprised",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "생각에 잠긴",
            "term": "pensive",
            "clause": "looking pensive",
            "categories": [
                "person"
            ]
        }
    ],
    "pose": [
        {
            "ko": "서 있는",
            "term": "standing",
            "clause": "standing",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "앉은",
            "term": "sitting",
            "clause": "sitting",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "걷는",
            "term": "walking",
            "clause": "walking",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "돌아보는",
            "term": "looking back over the shoulder",
            "clause": "looking back over the shoulder",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "기대선",
            "term": "leaning against a wall",
            "clause": "leaning against a wall",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "웅크린",
            "term": "curled up",
            "clause": "curled up",
            "categories": [
                "animal"
            ]
        },
        {
            "ko": "자는",
            "term": "asleep",
            "clause": "fast asleep",
            "categories": [
                "animal"
            ]
        },
        {
            "ko": "뛰는",
            "term": "mid-leap",
            "clause": "caught mid-leap",
            "categories": [
                "animal"
            ]
        },
        {
            "ko": "하품하는",
            "term": "yawning",
            "clause": "yawning",
            "categories": [
                "animal"
            ]
        },
        {
            "ko": "가만히 응시하는",
            "term": "staring at the camera",
            "clause": "staring straight at the camera",
            "categories": [
                "animal"
            ]
        }
    ],
    "outfit": [
        {
            "ko": "캐주얼",
            "term": "casual clothes",
            "clause": "in casual clothes",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "정장",
            "term": "a tailored suit",
            "clause": "in a tailored suit",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "코트",
            "term": "a long coat",
            "clause": "in a long coat",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "한복",
            "term": "hanbok",
            "clause": "wearing hanbok",
            "categories": [
                "person"
            ]
        },
        {
            "ko": "운동복",
            "term": "athletic wear",
            "clause": "in athletic wear",
            "categories": [
                "person"
            ]
        }
    ],
    "material": [
        {
            "ko": "세라믹",
            "term": "matte ceramic",
            "clause": "made of matte ceramic",
            "categories": [
                "object"
            ]
        },
        {
            "ko": "금속",
            "term": "brushed metal",
            "clause": "made of brushed metal",
            "categories": [
                "object"
            ]
        },
        {
            "ko": "나무",
            "term": "weathered wood",
            "clause": "made of weathered wood",
            "categories": [
                "object"
            ]
        },
        {
            "ko": "유리",
            "term": "clear glass",
            "clause": "made of clear glass",
            "categories": [
                "object"
            ]
        },
        {
            "ko": "플라스틱",
            "term": "glossy plastic",
            "clause": "made of glossy plastic",
            "categories": [
                "object"
            ]
        },
        {
            "ko": "천 · 직물",
            "term": "woven fabric",
            "clause": "made of woven fabric",
            "categories": [
                "object"
            ]
        },
        {
            "ko": "부드러운 털",
            "term": "soft fluffy fur",
            "clause": "with soft fluffy fur",
            "categories": [
                "animal"
            ]
        },
        {
            "ko": "짧은 털",
            "term": "short smooth fur",
            "clause": "with short smooth fur",
            "categories": [
                "animal"
            ]
        },
        {
            "ko": "깃털",
            "term": "sleek feathers",
            "clause": "with sleek feathers",
            "categories": [
                "animal"
            ]
        },
        {
            "ko": "콘크리트",
            "term": "exposed concrete",
            "clause": "built of exposed concrete",
            "categories": [
                "architecture"
            ]
        },
        {
            "ko": "벽돌",
            "term": "red brick",
            "clause": "built of red brick",
            "categories": [
                "architecture"
            ]
        },
        {
            "ko": "유리 · 강철",
            "term": "glass and steel",
            "clause": "built of glass and steel",
            "categories": [
                "architecture"
            ]
        },
        {
            "ko": "목조",
            "term": "timber",
            "clause": "built of timber",
            "categories": [
                "architecture"
            ]
        }
    ],
    "count": [
        {
            "ko": "하나",
            "term": "a single subject",
            "clause": "",
            "categories": [
                "person",
                "animal",
                "object"
            ]
        },
        {
            "ko": "둘",
            "term": "two subjects",
            "clause": "",
            "categories": [
                "person",
                "animal",
                "object"
            ]
        },
        {
            "ko": "셋",
            "term": "three subjects",
            "clause": "",
            "categories": [
                "person",
                "animal",
                "object"
            ],
            "warn": "셋부터는 정확한 수가 안 맞고, 털·색 같은 묘사가 일부에만 붙을 수 있어요"
        },
        {
            "ko": "여럿 (대략)",
            "term": "several subjects",
            "clause": "",
            "categories": [
                "person",
                "animal",
                "object"
            ],
            "warn": "여러 개는 수를 맞추기 어렵고 묘사가 뒤섞이기 쉬워요. 「많다」는 느낌까지만 전달됩니다"
        }
    ],
    # 주인공은 그대로 두고 **주변만** 채운다. clause 가 있어야 문장에 들어간다 —
    # `count` 는 clause 가 비어 있어 서술형에 안 실리고 주어를 고쳐서 일한다
    "crowd": [
        {
            "ko": "혼자",
            "term": "alone",
            "clause": "alone, with no one else around",
            "categories": [
                "person",
                "animal",
                "object"
            ]
        },
        {
            "ko": "몇 명 더",
            "term": "a few others",
            "clause": "with a few other people around in the background",
            "categories": [
                "person",
                "animal",
                "object"
            ]
        },
        {
            "ko": "붐비게",
            "term": "a crowd",
            "clause": "in a crowd of people",
            "categories": [
                "person",
                "animal",
                "object"
            ],
            "warn": "사람이 여럿이면 얼굴과 손이 무너지기 쉬워요. 뒤쪽 사람일수록 심합니다"
        }
    ],
    "weather": [
        {
            "ko": "맑음",
            "term": "clear sky",
            "clause": "under a clear sky",
            "categories": [
                "landscape",
                "architecture"
            ]
        },
        {
            "ko": "흐림",
            "term": "overcast",
            "clause": "on an overcast day",
            "categories": [
                "landscape",
                "architecture"
            ]
        },
        {
            "ko": "비",
            "term": "rain",
            "clause": "in the rain",
            "categories": [
                "landscape",
                "architecture"
            ]
        },
        {
            "ko": "눈",
            "term": "snowfall",
            "clause": "in falling snow",
            "categories": [
                "landscape",
                "architecture"
            ]
        },
        {
            "ko": "안개",
            "term": "fog",
            "clause": "wrapped in fog",
            "categories": [
                "landscape",
                "architecture"
            ]
        }
    ],
    "season": [
        {
            "ko": "봄",
            "term": "spring",
            "clause": "in spring with new green",
            "categories": [
                "landscape"
            ]
        },
        {
            "ko": "여름",
            "term": "summer",
            "clause": "in deep summer",
            "categories": [
                "landscape"
            ]
        },
        {
            "ko": "가을",
            "term": "autumn",
            "clause": "in autumn with turning leaves",
            "categories": [
                "landscape"
            ]
        },
        {
            "ko": "겨울",
            "term": "winter",
            "clause": "in winter when everything is bare",
            "categories": [
                "landscape"
            ]
        }
    ],
    "arch_style": [
        {
            "ko": "현대적",
            "term": "contemporary architecture",
            "clause": "in a contemporary style",
            "categories": [
                "architecture"
            ]
        },
        {
            "ko": "고전적",
            "term": "classical architecture",
            "clause": "in a classical style",
            "categories": [
                "architecture"
            ]
        },
        {
            "ko": "산업적",
            "term": "industrial architecture",
            "clause": "in an industrial style",
            "categories": [
                "architecture"
            ]
        },
        {
            "ko": "한국 전통",
            "term": "traditional Korean architecture",
            "clause": "in traditional Korean style",
            "categories": [
                "architecture"
            ]
        }
    ],
    "time_of_day": [
        {
            "ko": "이른 아침",
            "term": "early morning",
            "clause": "in the early morning",
            "verified": True
        },
        {
            "ko": "한낮",
            "term": "midday",
            "clause": "at midday",
            "verified": True
        },
        {
            "ko": "해질 무렵",
            "term": "dusk",
            "clause": "at dusk",
            "verified": True
        },
        {
            "ko": "한밤",
            "term": "night",
            "clause": "at night",
            "verified": True
        }
    ]
}

# 프롬프트에 넣는 순서
ORDER = [
    "subject",
    "expression",
    "pose",
    "outfit",
    "material",
    "arch_style",
    "environment",
    "weather",
    "season",
    "lighting",
    "time_of_day",
    "composition_shot",
    "composition_angle",
    "mood",
    "count",
    "crowd"
]

# 서술형 조립에서 어느 문장에 들어갈지.
# **여기 없으면 서술형 프롬프트에 안 들어간다** — 기준을 추가하면 반드시 등록한다.
SLOT = {
    "subject": 1,
    "expression": 1,
    "pose": 1,
    "outfit": 1,
    "material": 1,
    "arch_style": 1,
    "environment": 2,
    "weather": 2,
    "season": 2,
    "lighting": 2,
    "time_of_day": 2,
    "composition_shot": 3,
    "composition_angle": 3,
    "mood": 4,
    "count": 5,
    # 장소 문장에 붙는다. 「아주 넓게」로 장소가 문장 머리로 올라가도
    # 이 구절은 따로 남아 겹치지 않는다
    "crowd": 2
}

# 막연한 표현. 번역하지 말고 **되물어야** 하는 말들.
# 판정 프롬프트에 반드시 같이 보낸다 — 코드에만 두고 LLM 에 안 보내서
# 「좀 예쁘게」를 beautifully 로 번역해버린 적이 있다 (D11).
VAGUE_KO = [
    "예쁜",
    "예쁘게",
    "좋은",
    "좋게",
    "멋진",
    "멋지게",
    "고화질",
    "퀄리티",
    "분위기 있게"
]

# 모델이 원래 잘 못하는 것. 되묻지 말고 한계를 알려야 한다.
# hints 는 한국어 힌트 — 판정 프롬프트에 **반드시 같이 보낸다.**
# 코드에만 두고 LLM 에 안 보내서 오판했던 적이 있다 (D11).
KNOWN_HARD = {
    "hands": {
        "ko": "손 · 손가락",
        "hints": [
            "손가락",
            "손 모양",
            "손모양",
            "핸드",
            "손이 이상",
            "손가락이"
        ],
        "msg": "손 모양은 문장으로 고치기 어려운 편이에요. 시드를 바꿔 몇 번 더 뽑는 쪽이 빠릅니다."
    },
    "text": {
        "ko": "화면 속 글자",
        "hints": [
            "글자",
            "글씨",
            "텍스트",
            "철자",
            "간판 글",
            "문구가"
        ],
        "msg": "화면 속 글자는 철자가 깨지기 쉬워요. 글자가 중요하면 나중에 편집으로 넣는 쪽이 확실합니다."
    },
    "anatomy": {
        "ko": "해부학",
        "hints": [
            "팔이",
            "다리가",
            "관절",
            "비율이 이상",
            "몸이 이상",
            "자세가 이상"
        ],
        "msg": "팔다리·관절은 문장으로 고치기 어려운 편이에요. 구도를 바꿔 가리는 쪽이 빠릅니다."
    },
    "counting": {
        "ko": "정확한 개수",
        "hints": [
            "개로",
            "개씩",
            "두 개",
            "세 개",
            "네 개",
            "다섯",
            "갯수",
            "개수",
            "몇 명",
            "명인지",
            "명이",
            "몇 개",
            "몇 마리",
            "수가 안",
            "개수가"
        ],
        "msg": "정확한 개수는 맞추기 어려운 편이에요. 1~2개는 잘 나오지만 여러 개는 대략적으로 나옵니다."
    }
}
