# -*- coding: utf-8 -*-
"""모델 레지스트리 — 「무엇을 얼마나 크게 그리는가」의 정본.

FE 는 `{modelId, aspect, resolution}` 만 보낸다. 그것을 실제 파이프라인 인자로 바꾸는
규칙이 전부 여기 있다. 라우터도 워커도 이 표를 읽는다.

## 치수 — latent 은 항상 1024급, resolution 은 **업스케일 배수**다

SDXL 은 1024² 근방에서 학습됐다. 그보다 크게 뽑으면 인물이 둘로 갈라진다.
실측 0.43s/step(1Mpx 기준)으로 2048 네이티브 30스텝은 **62초**라 서버 데드라인(90초)에
너무 가깝다. 그래서 **크게 뽑지 않고 크게 키운다.**

latent 5종은 전부 64의 배수이고 픽셀 수가 1.00~1.03M 로 균일하다 —
비율을 바꿔도 생성 시간이 튀지 않는다.

⚠️ `4:5`(0.778 vs 0.800)와 `16:9`(1.750 vs 1.778)는 **정확한 비가 아니다.** 픽셀 예산 안에서
/64 를 만족하는 정확비 조합이 없다. 오차 ≤2.8% 이고, FE 는 응답의 `width`/`height` 로
그리므로 레이아웃은 깨지지 않는다.
"""
from typing import Dict, Tuple

# aspect -> latent (w, h). 전부 /64
LATENT: Dict[str, Tuple[int, int]] = {
    "1:1":  (1024, 1024),
    "4:5":  (896, 1152),
    "3:2":  (1216, 832),
    "16:9": (1344, 768),
    "9:16": (768, 1344),
}

# resolution -> 업스케일 배수
UPSCALE = {1024: 1.0, 1536: 1.5, 2048: 2.0}

ASPECTS = list(LATENT)
RESOLUTIONS = sorted(UPSCALE)


def _mult8(v: float) -> int:
    """VAE 가 8의 배수를 요구한다. 아니면 unet 이 거부한다."""
    return max(8, int(round(v / 8.0)) * 8)


def dimensions(aspect: str, resolution: int) -> dict:
    if aspect not in LATENT:
        raise ValueError("모르는 비율입니다: %s (가능: %s)" % (aspect, ", ".join(ASPECTS)))
    if resolution not in UPSCALE:
        raise ValueError("모르는 해상도입니다: %s (가능: %s)"
                         % (resolution, ", ".join(map(str, RESOLUTIONS))))
    lw, lh = LATENT[aspect]
    f = UPSCALE[resolution]
    return {"width": lw, "height": lh,                    # 실제로 그리는 크기
            "out_width": _mult8(lw * f), "out_height": _mult8(lh * f),
            "upscale": f}


# ── 기본 네거티브 프롬프트 ───────────────────────────────────
#
# **비워 두면 안 된다.** 확산 모델에서 네거티브는 선택이 아니라 위생에 가깝다.
# 비운 채로 내보냈더니 팔·손이 무너지고 소재가 엉뚱한 데로 새는 그림이 나왔다
# (2026-09-23 배포 확인). 화면은 「빼고 싶은 것」을 고급 설정에서만 받는데
# 대부분 안 적고 넘어가므로, **안 적어도 늘 붙게** 여기에 둔다.
#
# ⚠️ 사용자 입력을 **덮어쓰지 않는다.** `resolve()` 가 앞에 이어 붙인다 —
#    사용자가 적은 말을 지우면 「내 말이 안 먹혔다」가 된다.
#
# ⚠️ **손을 여기서 고치려 들지 않는다.** 사전의 `known_hard.hands` 가 적어 둔
#    대로 문장으로 해결되는 문제가 아니다. 빈도를 줄일 뿐이고, 사람이 여럿인
#    장면은 여전히 깨진다.
BASE_NEGATIVE = (
    "deformed hands, extra fingers, fused fingers, missing fingers, "
    "malformed limbs, extra limbs, extra arms, bad anatomy, disfigured, mutated, "
    "text, watermark, signature, jpeg artifacts"
)

# ── 모델 ─────────────────────────────────────────────────────
#
# fixed   사용자 값을 **무시하고 덮어쓴다.** clamp 가 아니다 (아래 참고)
# ranges  사용자가 고를 수 있는 폭
# ready   가중치가 디스크에 있나. false 면 GET /models 에서 빠진다 —
#         첫 요청 때 7GB 를 받으면 데드라인 안에 절대 못 들어온다
MODELS = {
    "sdxl-base": {
        # 이름이 **화면의 유일한 설명이다.** `<select>` 한 줄뿐이라 괄호에 넣는다.
        # 어디에 강한 모델인지 안 적으면 고르는 사람이 판단할 근거가 없다
        "name": "SDXL 1.0 (그림체 다양)",
        # 2026-09-23: 3 → 30. 토큰이 사라지는 곳이 생성 하나뿐인데 그게 너무 싸서
        # 경제가 안 돌았다. DB(V26)·BE 시험과 같이 올린다 — 셋이 갈리면 models-diff 가 운다
        "price_token": 30,
        "sort_order": 20,
        "repo": "stabilityai/stable-diffusion-xl-base-1.0",
        "loader": "plain",
        "defaults": {"steps": 25, "cfg_scale": 7.0, "negative_prompt": BASE_NEGATIVE},
        "ranges": {"steps": (20, 40), "cfg_scale": (3.0, 12.0)},
        "res_caps": {2048: {"max_steps": 20}},     # 2048 은 스텝을 잠근다
        "aspects": ASPECTS,
        "resolutions": [1024, 1536],               # 2048 은 실측 뒤에 연다
    },
    # SDXL base 를 사실적인 그림에서 눈에 띄게 앞선다고 보아 올린다 (2026-09-26).
    # 얼굴·피부·질감이 특히 다르다. 손·여러 사람이 무너지는 것은 **둘 다 같다** —
    # 그건 모델 등급이 아니라 장면 난이도 문제다.
    #
    # ⚠️ 커뮤니티 파인튜닝이라 가중치가 **fp16 전용 파일명**으로만 올라와 있다.
    #    sd-server 를 `--variant fp16` 으로 띄워야 로드된다.
    "juggernaut-xl": {
        "name": "Juggernaut XL (사실적 인물)",
        "price_token": 30,          # SDXL 과 같은 등급. 단가 인상(2026-09-23)에 맞춘다
        "sort_order": 15,
        "repo": "RunDiffusion/Juggernaut-XL-v9",
        "loader": "plain",
        # 이 파인튜닝은 cfg 를 낮게 쓰라고 안내한다. 실측으로도 4.5 가 프롬프트를
        # 가장 잘 따랐다 — 7.0·9.0 은 오히려 지시를 덜 따르고 대비만 세졌다
        "defaults": {"steps": 30, "cfg_scale": 4.5, "negative_prompt": BASE_NEGATIVE},
        "ranges": {"steps": (20, 40), "cfg_scale": (3.0, 12.0)},
        "aspects": ASPECTS,
        "resolutions": [1024, 1536],
    },
    # 우리 GPU 가 아니라 **외부 게이트웨이**에서 그린다. `backend: "gms"` 가 그 표시고,
    # `backends.backend_for()` 가 이걸 보고 보낼 곳을 고른다.
    #
    # 왜 같이 올리나 — SDXL 은 CLIP 을 텍스트 인코더로 써서 지시가 열 개쯤 되면 작은
    # 것부터 밀린다. 같은 시드로 다섯 번 뽑아 확인했다: 짧게 주면 픽셀 아트도 나오고
    # 밥도 먹는데, 길어지면 둘 다 사라졌다 (2026-09-26 실측). 이쪽은 LLM 기반
    # 인코더라 긴 문장을 따라간다.
    #
    # ⚠️ **시드·네거티브·스텝·cfg 가 전부 없다.** `fixed` 는 덮어쓸 값이 아예 없어서
    #    안 쓰고, `ignored` 로 「보내도 효과가 없다」를 화면에 알린다.
    #
    # ⚠️ **비율이 3종뿐이다.** 5종 중 가장 가까운 것으로 요청하고(`backends.gms_size`),
    #    돌아온 그림을 라우터가 우리 치수로 되맞춘다. 그래서 **사용자가 고른 비율이
    #    그대로 나온다** — 안쪽에서 최대 2.6% 늘어나지만 눈에 안 띈다.
    "gms-image": {
        "name": "GMS 이미지",
        # 외부 게이트웨이라 실제 비용이 나가지만, 사용자에게는 같은 등급으로 보인다.
        # 단가 인상(2026-09-23)에 맞춰 30 이다 — 갈라 두면 고를 때 이유를 설명할 수 없다
        "price_token": 30,
        "sort_order": 25,
        "backend": "gms",
        "repo": "",                       # 가중치를 안 받는다. 함대 표에도 안 올라간다
        "loader": "remote",
        "defaults": {},
        "ignored": ["negative_prompt", "seed", "steps", "cfg_scale"],
        "aspects": ASPECTS,
        "resolutions": [1024],            # 키우지 않는다. 원격이 이미 1024급으로 준다
    },
    "sdxl-lightning-4": {
        "name": "빠른 생성 (4스텝)",
        # 2026-09-23: 1 → 10. 위와 같은 이유
        "price_token": 10,
        "sort_order": 10,
        "repo": "ByteDance/SDXL-Lightning",
        "base": "stabilityai/stable-diffusion-xl-base-1.0",
        "unet_file": "sdxl_lightning_4step_unet.safetensors",
        "loader": "lightning",
        # 4스텝용으로 증류된 UNet 이다. steps=20 을 주면 에러 없이 돌지만
        # 디테일이 뭉개지고 채도가 튀며 시간이 5배가 된다 — **느려지고 나빠진다.**
        # 그래서 clamp 가 아니라 force 다.
        "fixed": {"steps": 4, "cfg_scale": 0.0},
        # cfg=0 이면 CFG 자체가 없어 네거티브 프롬프트가 아예 타지 않는다
        "ignored": ["negative_prompt"],
        "aspects": ASPECTS,
        "resolutions": [1024, 1536],
    },
}


def catalog(ready_of) -> list:
    """`GET /models` 응답. **엔진 세부는 내보내지 않는다.**

    FE 계약(StudioModelSchema)이 이미 id·name·priceToken·sortOrder·isActive·
    aspects·resolutions 만 받는다. 체크포인트 경로 같은 건 나갈 이유가 없다.
    `fixed`/`ignored` 는 더해서 준다 — 화면이 슬라이더를 아예 비활성화할 수 있게.
    """
    out = []
    for mid, m in sorted(MODELS.items(), key=lambda kv: kv[1]["sort_order"]):
        out.append({
            "id": mid, "name": m["name"], "priceToken": m["price_token"],
            "sortOrder": m["sort_order"], "isActive": bool(ready_of(mid)),
            "aspects": m["aspects"], "resolutions": m["resolutions"],
            "fixed": m.get("fixed", {}), "ignored": m.get("ignored", []),
            # **기준 그림에서 고칠 수 있나.** 화면이 이걸 보고 고쳐가기에서
            # 그림을 같이 보낼지, 시드만 물려줄지 고른다. 문구도 여기서 갈린다
            "canEdit": m.get("backend") == "gms",
        })
    return out


def resolve(model_id: str, req: dict) -> dict:
    """요청 -> 실제 인자. 무엇을 무시했는지 **반드시 함께 돌려준다.**

    조용히 고치면 BE 가 「steps 20 을 보냈는데 왜 4 가 오지」로 하루를 쓴다.
    """
    if model_id not in MODELS:
        raise ValueError("모르는 모델입니다: %s (가능: %s)"
                         % (model_id, ", ".join(sorted(MODELS))))
    m = MODELS[model_id]

    aspect = req.get("aspect") or "1:1"
    resolution = int(req.get("resolution") or 1024)
    if aspect not in m["aspects"]:
        raise ValueError("%s 는 %s 비율을 지원하지 않습니다" % (model_id, aspect))
    if resolution not in m["resolutions"]:
        raise ValueError("%s 는 %s 해상도를 지원하지 않습니다" % (model_id, resolution))

    dim = dimensions(aspect, resolution)
    applied, overridden, warnings = dict(m.get("defaults", {})), {}, []

    # 1) 사용자 값 — 범위 안으로 clamp
    for key, (lo, hi) in m.get("ranges", {}).items():
        if req.get(key) is None:
            continue
        want = type(lo)(req[key])
        got = min(hi, max(lo, want))
        applied[key] = got
        if got != want:
            overridden[key] = {"requested": want, "used": got}
            warnings.append("%s 는 %s~%s 범위입니다." % (key, lo, hi))

    # 2) 해상도별 상한
    for key, cap in (m.get("res_caps", {}).get(resolution) or {}).items():
        if key.startswith("max_") and applied.get(key[4:], 0) > cap:
            k = key[4:]
            overridden[k] = {"requested": applied[k], "used": cap}
            applied[k] = cap
            warnings.append("%s 해상도에서는 %s 가 %s 로 제한됩니다." % (resolution, k, cap))

    # 3) 고정값 — 사용자 값을 **덮어쓴다.** 마지막에 적용해야 아무도 못 뒤집는다
    for key, val in m.get("fixed", {}).items():
        want = req.get(key)
        applied[key] = val
        if want is not None and want != val:
            overridden[key] = {"requested": want, "used": val}
    if m.get("fixed"):
        warnings.append("%s 는 %s 고정 모델입니다. 요청값을 무시했습니다."
                        % (model_id, " · ".join("%s=%s" % kv for kv in m["fixed"].items())))
    for key in m.get("ignored", []):
        if req.get(key):
            overridden[key] = {"requested": req[key], "used": ""}
            warnings.append("%s 는 이 모델에서 효과가 없습니다." % key)

    # 4) 네거티브는 **이어 붙인다.** 위 단계들과 달리 덮어쓰지 않는다 —
    #    사용자가 적은 말을 지우면 「내 말이 안 먹혔다」가 되고, 그건 우리가
    #    없애려던 것이다. 기본값을 앞에 두는 이유는 뒤가 잘릴 때 사용자 말이
    #    남게 하려는 것이다 (CLIP 은 77토큰에서 끊는다).
    #
    #    `ignored` 에 든 모델(cfg 0 이라 네거티브가 안 타는 lightning)은 건너뛴다.
    if "negative_prompt" not in m.get("ignored", []):
        user_neg = (req.get("negative_prompt") or "").strip()
        base_neg = (m.get("defaults", {}) or {}).get("negative_prompt", "")
        applied["negative_prompt"] = ", ".join(x for x in (base_neg, user_neg) if x)

    applied.update(width=dim["width"], height=dim["height"])
    return {"model_id": model_id, "applied": applied, "overridden": overridden,
            "warnings": warnings, "dim": dim, "spec": m}
