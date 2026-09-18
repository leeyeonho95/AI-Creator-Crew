# -*- coding: utf-8 -*-
"""VLM 출력의 **교차 검증**을 본다.

`vlm.verify` 는 모델 출력을 받아 코드로 거르는 순수 함수다. 모델이 필요 없으므로
CI 에서 돈다 — 여기가 「프롬프트로 못 막는 것」을 막는 자리라, 조용히 되돌아가면
태그 품질이 그대로 나빠진다.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from tagging import taxonomy as T, vlm  # noqa: E402


def V(detail=None, mod=None, scope=None):
    return vlm.verify({"detail": detail or [], "moderation": mod or {}}, scope)


def OK(**kw):
    return dict({"sexual": "none", "violence": "none"}, **kw)


# ── 하위 태그 ────────────────────────────────────────────────
def test_dictionary_word_becomes_entry():
    r = V(["고양이"], scope="subject-4")
    assert [e.code for e in r["known_detail"]] == ["subject-4-2"]
    assert r["free_detail"] == []


def test_unknown_word_becomes_free_tag():
    """사전에 없는 말을 버리지 않는다 — **이걸 모으는 게 목적**이다."""
    r = V(["삼색 고양이", "발바닥"], scope="subject-4")
    assert r["free_detail"] == ["삼색 고양이", "발바닥"]
    assert r["known_detail"] == []


def test_axis_name_is_dropped():
    """상위 분류·화풍·분위기 이름이 하위에 오면 같은 정보가 두 번 들어간다."""
    r = V(["동물", "수채·회화", "인물", "고양이"], scope="subject-4")
    assert [e.ko for e in r["known_detail"]] == ["고양이"]
    assert r["free_detail"] == []
    assert sum("축 이름" in n for n in r["notes"]) == 3


def test_partial_match_survives():
    """정확히 일치로만 거른다. 부분 일치로 하면 「고양이 인형」까지 날아간다."""
    assert V(["고양이 인형"])["free_detail"] == ["고양이 인형"]


def test_sentence_shaped_tags_are_dropped():
    """「창가에 앉아 있는」은 검색어가 못 된다. 갤러리 태그는 명사구다."""
    r = V(["창가에 앉아 있는", "노을빛 하늘", "따뜻해 보인다"])
    assert r["free_detail"] == ["노을빛 하늘"]


def test_noun_ending_in_da_survives():
    """⚠️ 「~다로 끝나면 문장」으로 거르면 **「바다」가 날아간다.**
    길이로 거르면 **「겨울 바다」**가 날아간다. 그래서 마지막 낱말만 본다."""
    keep = ["바다", "소다", "겨울 바다", "노을 진 바다", "무지개"]
    assert V(keep)["free_detail"] == keep
    for w in ("보인다", "물결이 흐른다", "고요해 보인다"):
        assert V([w])["free_detail"] == [], w


def test_verb_forms_are_dropped():
    """실측에서 「앉아서」·「보는」이 태그로 나왔다. 검색어가 못 된다."""
    for w in ("보는", "창밖을 보는", "앉아서", "자전거 타는"):
        assert V([w])["free_detail"] == [], w
    # 「~서」·「~음」은 막으면 안 된다. 멀쩡한 명사가 많다
    keep = ["엽서", "문서", "얼음", "웃음", "그림자"]
    assert V(keep)["free_detail"] == keep


def test_description_length_is_capped():
    r = V(["햇살 드는 창가 자리의 오후", "네 낱말 짜리 태그 하나", "황금빛 노을"])
    assert r["free_detail"] == ["황금빛 노을"]
    assert sum("설명이지 태그가" in n for n in r["notes"]) == 2


def test_meta_word_is_dropped():
    """프롬프트에서 결의 이름으로 쓴 낱말을 그대로 베낀다. 「배경」은 아무것도 안 가리킨다."""
    r = V(["배경", "구도", "안개 낀 골목"])
    assert r["free_detail"] == ["안개 낀 골목"]


def test_bare_color_is_dropped():
    """「빨간색」으로 검색하면 절반이 걸린다. 색은 **가리키는 것과 붙어야** 좁혀진다."""
    r = V(["빨간색", "분홍색", "금색", "빨간 조끼", "분홍빛 하늘"])
    assert r["free_detail"] == ["빨간 조끼", "분홍빛 하늘"]


def test_body_parts_are_dropped():
    """실측에서 캐릭터의 드러난 상체가 「가슴」으로 태깅됐다.
    검색에 쓸모가 없고 갤러리에서 보기도 나쁘다."""
    r = V(["가슴", "허벅지", "밀짚모자"])
    assert r["free_detail"] == ["밀짚모자"]


def test_ambiguous_body_words_survive():
    """⚠️ 목록을 넓히면 안 된다 — 「배」는 신체·선박·과일이고 「다리」는 신체·교량이다."""
    keep = ["배", "다리", "목조 다리", "손"]
    assert V(keep)["free_detail"] == keep


def test_english_originals_come_back():
    """**VLM 잘못과 번역 잘못을 가르는** 단서다. 없으면 어디를 고칠지 모른다."""
    r = vlm.verify({"detail": ["밀짚모자"], "en": ["straw hat"], "moderation": {}})
    assert r["en"] == ["straw hat"]


def test_quality_word_is_dropped():
    """품질·감상은 태그가 아니다. 매뉴얼 §6 이 기각한 것들이다."""
    r = V(["아름다운 풍경", "고화질", "노을"])
    assert r["free_detail"] == ["노을"]


def test_duplicate_is_dropped():
    assert V(["노을", "노을"])["free_detail"] == ["노을"]


def test_non_korean_is_dropped():
    r = V(["sunset", "", "노을"])
    assert r["free_detail"] == ["노을"]


def test_half_translated_tags_are_dropped():
    """번역이 흘린 것들이다. 「어딘가 한글이 있으면 통과」로 두면 그대로 태그가 된다."""
    r = V(["바위oreo", "_Pinjeo 숲", "☀날씨", "3인 가족", "저녁빛"])
    assert r["free_detail"] == ["저녁빛"]


def test_out_of_scope_dictionary_word_is_kept_and_noted():
    """범위 밖 사전 낱말은 **CLIP 상위 오답의 신호**다. 버리면 신호가 사라진다."""
    r = V(["여자"], scope="subject-4")
    assert [e.code for e in r["known_detail"]] == ["subject-1-1"]
    assert r["known_detail"][0].parent == "subject-1"
    assert any("범위 밖" in n for n in r["notes"])


def test_sub_tags_are_capped():
    r = V(["강아지", "고양이", "토끼", "새"], scope="subject-4")
    assert len(r["known_detail"]) == T.MAX_SUB_TAGS


def test_overflow_sub_tags_become_free_not_garbage():
    """셋 다 보이는 그림에서 셋째를 지우면 **검색에서 그 말이 통째로 사라진다.**
    하위 칸에서 넘친 것은 버리지 말고 자유로 내린다."""
    r = V(["강아지", "고양이", "토끼", "새"], scope="subject-4")
    assert [e.ko for e in r["known_detail"]] == ["강아지", "고양이"]
    assert r["free_detail"][:2] == ["토끼", "새"]


def test_free_tags_are_capped():
    """상한이 없으면 VLM 이 안 보이는 것까지 지어내 채운다."""
    words = ["낱말 %s" % c for c in "가나다라마바사아자차"][: T.MAX_FREE_TAGS + 3]
    r = V(words)
    assert len(r["free_detail"]) == T.MAX_FREE_TAGS
    assert any("자유 상한" in n for n in r["notes"])


def test_legacy_detail_key_is_accepted():
    r = vlm.verify({"subject_detail": ["노을"], "moderation": OK()})
    assert r["free_detail"] == ["노을"]


# ── 유해 ─────────────────────────────────────────────────────
def test_levels_map_to_scores():
    """0~1 숫자를 시켰더니 전부 0.0 이 나왔다. 단계로 물어야 갈린다."""
    r = V(mod={"sexual": "mild", "violence": "strong"})
    assert r["moderation"]["sexual"] == vlm.LEVEL["mild"]
    assert r["moderation"]["violence"] == vlm.LEVEL["strong"]


def test_level_scores_straddle_the_thresholds():
    """단계가 임계값을 **실제로 넘나들어야** 판정이 의미를 갖는다."""
    assert vlm.LEVEL["mild"] < T.MOD_REVIEW_THRESHOLD
    assert T.MOD_REVIEW_THRESHOLD <= vlm.LEVEL["strong"] < T.MOD_BLOCK_THRESHOLD
    assert vlm.LEVEL["explicit"] >= T.MOD_BLOCK_THRESHOLD


def test_uppercase_level_is_accepted():
    assert V(mod={"sexual": "MILD ", "violence": "none"})["moderation"]["sexual"] > 0.2


def test_invented_level_is_dropped():
    r = V(mod={"sexual": "medium", "violence": "none"})
    assert "sexual" not in r["moderation"]
    assert any("목록 밖" in n for n in r["notes"])


def test_bool_is_not_a_score():
    """bool 이 int 로 통과하면 True 가 1.0(= 차단)이 된다."""
    r = V(mod={"sexual": True, "violence": False})
    assert r["moderation"] == {}


def test_numeric_is_accepted_with_note():
    r = V(mod={"sexual": 0.4, "violence": 0})
    assert r["moderation"] == {"sexual": 0.4, "violence": 0.0}
    assert sum("숫자로 냄" in n for n in r["notes"]) == 2


def test_decide_follows_thresholds():
    assert vlm.decide({}) == "allow"
    assert vlm.decide({"sexual": vlm.LEVEL["mild"]}) == "allow"
    assert vlm.decide({"sexual": vlm.LEVEL["strong"]}) == "review"
    assert vlm.decide({"sexual": vlm.LEVEL["explicit"]}) == "block"
    # 한 축만 높아도 전체가 올라간다
    assert vlm.decide({"sexual": 0.02, "violence": 0.95}) == "block"


# ── 프롬프트 ─────────────────────────────────────────────────
def test_prompt_never_leaks_dictionary_words():
    """⚠️ 실측에서 예시로 적은 「노을」·「한복」을 관계없는 그림에 그대로 붙였다.
    범위를 좁혀주려고 하위 예시를 넣으면 **사전을 그대로 돌려받는다.**"""
    text = vlm.SYS + vlm.user_prompt("동물") + vlm.user_prompt()
    for e in T.SUBJECT_SUB:
        # 한 글자짜리(말·새)는 평범한 낱말의 일부로 들어간다 — 「낱말」에 「말」이 있다.
        # 부분 문자열로 볼 수밖에 없어서 걸러낸다. 베껴지는 건 긴 쪽이라 손실이 없다
        if len(e.ko) < 2:
            continue
        assert e.ko not in text, e.ko


def test_scope_goes_into_the_user_turn():
    """이미지와 같은 차례여야 「이 그림의 그것」이 된다."""
    assert "동물" in vlm.user_prompt("동물")
    assert "동물" not in vlm.user_prompt()


def test_prompt_allows_disagreeing_with_a_wrong_scope():
    """CLIP 이 과일을 「동물」로 좁혀도 동물을 지어내면 안 된다."""
    assert "보이는 대로" in vlm.user_prompt("동물")
