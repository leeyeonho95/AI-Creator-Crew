# -*- coding: utf-8 -*-
"""태거 — CLIP 임베딩으로 축마다 가장 가까운 항목을 고른다.

**생성형 VLM 이 아니다.** 문장을 만들어내지 않고, 미리 써둔 후보 중에서 고르기만 한다.
그래서 빠르고(0.1~1초) 답이 코드로 바로 떨어진다.

무거운 계산은 이미지 임베딩 한 번뿐이다. 축이 셋이어도 그 뒤는 거의 공짜다.

실측 (생성 표본 48장, ViT-L/14)
    화풍 88% · 주제 75%
    더 크고 비싼 모델이 오히려 나빴다 — SigLIP so400m 77%, CLIP-L/336 83%.
    올린 건 모델이 아니라 **분류 문장을 다듬은 것**이었다 (화풍 77 -> 88).
"""
from typing import Dict, List

from . import taxonomy as T
from .schema import Tag


def _feats(out):
    """transformers 5 부터 get_*_features 가 텐서가 아니라 출력 객체를 돌려준다.
    실제 값은 pooler_output 에 있다. 두 버전 다 돌아가게 둔다."""
    return out if hasattr(out, "norm") else out.pooler_output


class ClipTagger:
    def __init__(self, name: str):
        import torch
        from transformers import AutoModel, AutoProcessor

        self.torch = torch
        self.device = "cuda" if torch.cuda.is_available() else "cpu"
        self.name = name
        # AutoModel 로 받으면 CLIP 과 SigLIP 을 같은 코드로 쓴다
        self.model = AutoModel.from_pretrained(name).to(self.device).eval()
        self.proc = AutoProcessor.from_pretrained(name)
        # SigLIP 은 텍스트를 고정 길이로 채워야 한다. padding=True 면 결과가 망가진다
        self._pad = "max_length" if "siglip" in name.lower() else True

        # 축별 문장 임베딩은 **한 번만** 만들어 둔다. 요청마다 다시 만들면 낭비다
        self.text: Dict[str, object] = {}
        for ax in T.AXES.values():
            if not ax.entries:
                continue
            vecs = []
            for e in ax.entries:
                v = self._embed_text(e.prompts)
                # 한 항목의 문장 여럿을 **평균 낸다.** 한 문장은 표현에 휘둘린다
                vecs.append(v.mean(dim=0, keepdim=True))
            m = torch.cat(vecs, dim=0)
            self.text[ax.name] = m / m.norm(dim=-1, keepdim=True)

    def _embed_text(self, prompts: List[str]):
        with self.torch.no_grad():
            b = self.proc(text=prompts, return_tensors="pt",
                          padding=self._pad).to(self.device)
            v = _feats(self.model.get_text_features(**b))
        return v / v.norm(dim=-1, keepdim=True)

    def __call__(self, data: bytes) -> Dict[str, List[Tag]]:
        import io
        from PIL import Image
        img = Image.open(io.BytesIO(data)).convert("RGB")
        with self.torch.no_grad():
            b = self.proc(images=img, return_tensors="pt").to(self.device)
            v = _feats(self.model.get_image_features(**b))
        v = v / v.norm(dim=-1, keepdim=True)

        out: Dict[str, List[Tag]] = {}
        for name in T.AXIS_ORDER:
            ax = T.AXES[name]
            if not ax.entries:
                out[name] = []
                continue
            # 100 은 CLIP 의 관례적인 온도값이다. 없으면 softmax 가 거의 평평해진다
            probs = (100.0 * v @ self.text[name].T).softmax(dim=-1)[0]
            order = probs.argsort(descending=True)[: ax.max_tags]
            picked = [Tag(code=ax.entries[int(i)].code,
                          confidence=round(float(probs[i]), 4)) for i in order]
            # 화풍은 확신이 낮아도 하나는 보낸다 — 비면 월드컵에서 겨룰 상대가 없다
            keep = [t for t in picked if t.confidence >= ax.min_confidence]
            out[name] = keep if len(keep) >= ax.min_tags else picked[: max(ax.min_tags, 0)]
        return out


class MockTagger:
    """모델 없이 **같은 모양**의 답을 낸다.

    같은 이미지면 항상 같은 결과다. 무작위로 하면 BE 가 두 번 호출해 다른 답을 받았을 때
    연동이 틀린 건지 Mock 이 그런 건지 구분할 수 없다.
    """
    name = "mock-v0"

    def __call__(self, data: bytes) -> Dict[str, List[Tag]]:
        import hashlib
        out: Dict[str, List[Tag]] = {}
        for name in T.AXIS_ORDER:
            ax = T.AXES[name]
            if not ax.entries:
                out[name] = []
                continue
            h = hashlib.sha256(data + name.encode()).digest()
            start = h[0] % len(ax.entries)
            n = 1 + (h[1] % ax.max_tags)
            out[name] = [
                Tag(code=ax.entries[(start + i) % len(ax.entries)].code,
                    confidence=round(0.92 - i * 0.15, 4))
                for i in range(n)
            ]
        return out
