# -*- coding: utf-8 -*-
"""태깅 규칙 검증.

**모델 정확도를 재지 않는다.** 그건 eval/ 이 하는 일이고 CI 에서 돌릴 만한 게 아니다.
여기서 지키는 건 **규칙**이다 — 어휘 개수, 축별 상한, 편집 권한, 실패 정책.

이런 건 전부 「고치다 조용히 깨지는」 종류다. 표현을 옮기다 하나 잃거나,
화풍을 수정 가능하게 바꿔버리거나, 유해 실패를 통과시키거나.
사람 눈으로는 안 보이고 서비스에서만 터진다.
"""
import os
import sys

# 경로와 MODEL_BACKEND 는 conftest.py 가 먼저 잡는다
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import pytest  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from app import app  # noqa: E402
from tagging import taxonomy as T  # noqa: E402

c = TestClient(app)
PNG = bytes.fromhex(
    "89504e470d0a1a0a0000000d494844520000000100000001080600000"
    "01f15c4890000000a49444154789c6360000002000100ffff03000006"
    "000557bfabd40000000049454e44ae426082")


# ── 어휘 ─────────────────────────────────────────────────────
def test_vocabulary_counts_are_locked():
    """옮기거나 고치다 **조용히 잃는 것**을 막는다.

    실제로 겪은 사고다 — 정규식 하나 때문에 기준 6개가 사라졌는데
    아무 에러도 안 났다."""
    # 2026-09-17 에 사이버·SF 와 빈티지·레트로를 뺐다 (taxonomy 주석 참고)
    assert len(T.STYLE) == 7, "화풍 7개"
    assert len(T.SUBJECT) == 9, "주제 9개"
    assert len(T.MOOD) == 9, "분위기 9개"


def test_codes_are_unique():
    for entries in (T.STYLE, T.SUBJECT):
        codes = [e.code for e in entries]
        assert len(codes) == len(set(codes))


def test_every_entry_has_prompts():
    for ax in T.AXES.values():
        for e in ax.entries:
            assert e.prompts, "%s 에 문장이 없다" % e.code
            assert e.ko


def test_subject_prompts_are_medium_neutral():
    """주제 문장에 photo/photography 가 들어가면 사진 쪽으로 쏠려서
    **그림으로 그린 음식·풍경이 제 칸을 못 찾는다.**

    실측으로 확인했다 — 이걸 걷어내자 62% -> 75% 가 됐다.
    화풍은 화풍 축이 판단한다. 여기서 또 세면 안 된다."""
    bad = [(e.code, p) for e in T.SUBJECT for p in e.prompts
           if "photo" in p.lower()]
    assert not bad, "매체 어휘가 남아 있다: %s" % bad


# ── 축 규칙 ──────────────────────────────────────────────────
def test_style_axis_is_locked_and_required():
    """매칭 기준이라 사용자가 바꾸면 **유리한 칸으로 옮길 수 있다.**
    비어도 안 된다 — 겨룰 상대가 없어진다."""
    ax = T.AXES["style"]
    assert ax.purpose == "matching"
    assert ax.editable is False
    assert ax.max_tags == 1 and ax.min_tags == 1


def test_recommend_axes_are_editable():
    for n in ("subject", "mood"):
        assert T.AXES[n].purpose == "recommend"
        assert T.AXES[n].editable is True


def test_tag_counts_match_what_we_decided():
    """화면·BE·모델이 **같은 숫자**를 봐야 한다. 서버가 정본이다."""
    assert T.AXES["style"].max_tags == 1
    assert T.AXES["subject"].max_tags == 2, "상위 2개 (2026-09-17 에 3 -> 2)"
    assert T.AXES["mood"].max_tags == 2
    assert T.MAX_SUB_TAGS == 2
    assert T.MAX_FREE_TAGS == 7
    v = c.get("/vocabulary").json()
    assert v["max_sub_tags"] == T.MAX_SUB_TAGS
    assert v["max_free_tags"] == T.MAX_FREE_TAGS


def test_vocabulary_carries_axis_rules():
    """BE 가 이걸로 편집 화면을 그린다. 빠지면 화풍이 편집 가능해진다."""
    v = c.get("/vocabulary").json()
    axes = {a["name"]: a for a in v["axes"]}
    assert set(axes) == set(T.AXIS_ORDER)
    assert axes["style"]["editable"] is False
    assert axes["subject"]["editable"] is True
    for a in axes.values():
        for k in ("ko", "purpose", "max_tags", "min_tags", "entries"):
            assert k in a
    assert v["moderation"]["public"] is False
    assert v["moderation"]["editable"] is False


def test_every_vocabulary_entry_carries_a_sub_list():
    """**하위 항목에도 `sub` 키가 있어야 한다. 비어 있어도 있어야 한다.**

    BE 의 AiVocabularySyncService 가 모든 항목에서 sub 를 찾고, 하나라도
    없으면 "sub list must be present" 로 어휘 동기화 전체를 중단한다.
    중단되면 Tag 표에 subject·mood 가 한 줄도 안 들어가고, 분석은 200 을
    받고도 "unknown AI tag: subject-6" 로 전부 실패한다.

    2026-09-21 dev 에서 실제로 그랬다. 부모에만 sub 를 실어 보내고 자식에는
    빼먹었는데, style 축은 자식이 없어서 끝까지 증상이 안 보였다."""
    v = c.get("/vocabulary").json()
    for ax in v["axes"]:
        for e in ax["entries"]:
            assert "sub" in e, "%s 에 sub 가 없다" % e["code"]
            for child in e["sub"]:
                assert "sub" in child, "%s 에 sub 가 없다" % child["code"]
                assert child["sub"] == [], "하위의 하위는 지원하지 않는다"
                assert child["code"].startswith(e["code"] + "-"),                     "하위 코드는 부모 코드로 시작해야 한다: %s" % child["code"]


# ── 응답 ─────────────────────────────────────────────────────
def test_analyze_response_follows_rules():
    o = c.post("/analyze", files={"file": ("x.png", PNG, "image/png")}).json()
    assert set(o["tags"]) == set(T.AXIS_ORDER)
    assert len(o["tags"]["style"]) == 1, "화풍은 정확히 1개"
    # 상한은 상위에만 걸린다. 하위는 같은 배열에 나란히 들어오되 따로 센다
    parents = [t for t in o["tags"]["subject"] if not t.get("parent")]
    subs = [t for t in o["tags"]["subject"] if t.get("parent")]
    assert len(parents) <= T.AXES["subject"].max_tags
    assert len(subs) <= T.MAX_SUB_TAGS
    for t in subs:
        assert t["code"].startswith(t["parent"] + "-"), "코드 계층이 안 맞는다"
    codes = {e.code for ax in T.AXES.values() for e in ax.entries}
    for ts in o["tags"].values():
        for t in ts:
            assert t["code"] in codes, "어휘 밖의 코드: %s" % t["code"]
            assert 0 <= t["confidence"] <= 1


def test_missing_image_is_400():
    assert c.post("/analyze").status_code == 400


def test_tagging_failure_does_not_allow_image():
    """티켓(-178)의 「AI 오류가 등록을 막지 않는다」는 **태그에만** 맞는 말이다.
    유해에 그대로 적용하면 판별이 죽은 동안 유해물이 공개된다."""
    o = c.post("/analyze?_fail=tagging",
               files={"file": ("x.png", PNG, "image/png")}).json()
    assert o["tagging"]["status"] == "failed"
    assert o["tags"]["style"] == []
    assert o["moderation"]["decision"] in ("review", "block")


def test_moderation_failure_still_has_decision():
    """BE 가 빈 값을 만나 어떻게 할지 고민하지 않게 한다."""
    o = c.post("/analyze?_fail=moderation",
               files={"file": ("x.png", PNG, "image/png")}).json()
    assert o["moderation"]["status"] == "failed"
    assert o["moderation"]["decision"] == "review"


def test_moderation_thresholds_are_ordered():
    assert 0 < T.MOD_REVIEW_THRESHOLD < T.MOD_BLOCK_THRESHOLD <= 1


# ── 인증 ─────────────────────────────────────────────────────
def test_internal_key_is_enforced(monkeypatch):
    import config
    monkeypatch.setattr(config, "INTERNAL_KEY", "secret")
    r = c.post("/analyze", files={"file": ("x.png", PNG, "image/png")})
    assert r.status_code == 401
    r = c.post("/analyze", files={"file": ("x.png", PNG, "image/png")},
               headers={"X-Internal-Key": "secret"})
    assert r.status_code == 200


def test_health():
    o = c.get("/health").json()
    assert o["ok"] is True and o["backend"] == "mock"


# ── 혼합 엔진 ────────────────────────────────────────────────
async def mod_ok(image):
    """유해 단독 호출의 가짜. **테스트가 망을 타면 안 된다** — CI 에서 ollama 가 없다"""
    return {"moderation": {"sexual": "none", "violence": "none"}}, {"model": "fake-vlm"}


def post(engine=None):
    q = "?engine=%s" % engine if engine else ""
    return c.post("/analyze" + q, files={"file": ("x.png", PNG, "image/png")}).json()


def test_default_engine_never_calls_the_vlm():
    """⚠️ 기본값을 hybrid 로 두면 VLM 이 없는 곳에서 **요청마다** 연결을 시도한다.
    주소가 살아 있되 응답이 없으면 VLM_TIMEOUT(180초)까지 붙들린다."""
    import config
    from tagging import vlm

    async def boom(*a, **k):
        raise AssertionError("기본 엔진이 VLM 을 불렀다")

    assert config.TAG_ENGINE == "clip"
    with pytest.MonkeyPatch.context() as m:
        m.setattr(vlm, "ask", boom)
        assert post()["tagging"]["status"] == "ok"


def test_timings_split_the_stages(monkeypatch):
    """합계만 보면 **어디가 느린지 모른다.** 혼합은 CLIP 0.1초와 VLM 3초가 섞여 있다."""
    from tagging import vlm

    async def fake(image, scope_ko=None, aspects=None):
        return ({"detail": ["노을"], "moderation": {}},
                {"model": "fake-vlm", "load_ms": 4200.0})

    monkeypatch.setattr(vlm, "ask", fake)
    monkeypatch.setattr(vlm, "ask_mod", mod_ok)
    o = post("hybrid")
    assert set(o["timings"]) == {"fetch", "clip", "vlm", "vlm_load", "translate", "vlm_mod"}
    assert o["timings"]["vlm_load"] == 4200
    assert o["elapsed_ms"] >= o["timings"]["clip"]
    # CLIP 만 쓰면 VLM 칸이 아예 없어야 한다 — 0 으로 두면 「빨랐다」로 읽힌다
    assert "vlm" not in post("clip")["timings"]


def test_moderation_failure_keeps_the_tags(monkeypatch):
    """유해를 따로 부르므로 **그쪽이 죽어도 태그는 살아야 한다.**
    한 호출에 묶어두면 잘 받아둔 태그까지 같이 버려진다."""
    from tagging import vlm

    async def fake(image, scope_ko=None, aspects=None):
        return ({"detail": ["노을빛 하늘"]}, {"model": "fake-vlm"})

    async def boom(image):
        raise RuntimeError("ollama 없음")

    monkeypatch.setattr(vlm, "ask", fake)
    monkeypatch.setattr(vlm, "ask_mod", boom)
    o = post("hybrid")
    assert o["tagging"]["status"] == "ok"
    assert o["free_tags"] == ["노을빛 하늘"]
    # 유해는 못 냈다 -> 통과시키지 않는다
    assert o["moderation"]["status"] == "failed"
    assert o["moderation"]["decision"] == "review"


def test_hybrid_falls_back_to_clip_when_vlm_dies(monkeypatch):
    """VLM 은 장당 2~5초짜리 외부 호출이라 떨어질 때가 있다. 그때 하위 칸이
    비는 것보다 CLIP 것이 남는 게 낫다 — 이미 계산돼 있어서 대체가 공짜다."""
    from tagging import vlm

    async def boom(*a, **k):
        raise RuntimeError("ollama 없음")

    monkeypatch.setattr(vlm, "ask", boom)
    o = post("hybrid")
    assert o["tagging"]["status"] == "ok", "VLM 이 죽어도 태깅은 성공이다"
    assert len(o["tags"]["style"]) == 1
    assert "VLM 실패" in o["model"]["tagger"]
    # 유해는 못 냈으므로 통과시키지 않는다
    assert o["moderation"]["decision"] == "review"


def test_hybrid_replaces_clip_subs_with_vlm_ones(monkeypatch):
    """하위 계층의 **주인은 하나여야 한다.** 둘 다 넣으면 같은 칸에 두 벌이 쌓인다."""
    from tagging import vlm

    async def fake(image, scope_ko=None, aspects=None):
        return ({"detail": ["고양이", "삼색 고양이", "아름다운"]}, {"model": "fake-vlm"})

    monkeypatch.setattr(vlm, "ask", fake)
    monkeypatch.setattr(vlm, "ask_mod", mod_ok)
    o = post("hybrid")
    subs = [t for t in o["tags"]["subject"] if t.get("parent")]
    assert [t["code"] for t in subs] == ["subject-4-2"]
    assert o["free_tags"] == ["삼색 고양이"], "품질 표현은 걸러진다"
    # 사전에 올릴 때 자리를 정하는 값이다. 없으면 어디에 넣을지 알 수 없다
    assert o["free_parent"] == o["tags"]["subject"][0]["code"]
    assert o["moderation"]["decision"] == "allow"
    assert "fake-vlm" in o["model"]["tagger"]


def test_harvest_engine_sends_no_scope(monkeypatch):
    """수확은 **범위 없이** 돌린다. 좁혀서 받으면 수확물이 기존 분류 안쪽으로만 모인다."""
    from tagging import vlm
    seen = {}

    async def fake(image, scope_ko=None, aspects=None):
        seen["scope"] = scope_ko
        return ({"detail": ["노을"], "moderation": {}}, {"model": "fake-vlm"})

    monkeypatch.setattr(vlm, "ask", fake)
    monkeypatch.setattr(vlm, "ask_mod", mod_ok)
    o = post("vlm")
    assert seen["scope"] is None
    assert o["free_tags"] == ["노을"] and o["free_parent"] is None
    assert o["tags"]["style"] == [], "수확 모드는 축을 판정하지 않는다"
