# -*- coding: utf-8 -*-
"""작업 종류 -> 로컬 HTTP 경로.

**표를 두는 이유가 있다.** 메시지가 경로를 직접 들고 오게 하면, 큐에 들어온 문자열이
이 서버 안의 아무 주소나 부를 수 있게 된다. 큐는 우리 것이지만 그 앞단은 아니다.
받을 작업은 여기 적힌 것뿐이고, **이 표가 곧 타입 레지스트리다.**

이름은 05_ML 엔드포인트와 **1:1** 이다. 인계 문서의 네 가지
(`vlm_tag`·`clip_classify`·`llm_coach`·`text_to_image`)는 쓰지 않는다 —
앞의 둘은 `/analyze` 한 방이고(쪼개면 같은 이미지를 터널로 두 번 나른다),
`llm_coach` 하나에는 요청·응답 모양이 다른 여섯 개가 들어간다.

    kind  json    본문에 JSON
          form    multipart. /analyze 가 File/Form 으로 받는다
          params  쿼리스트링
"""
ROUTES = {
    # 이미지
    "image.generate":      ("POST", "/generate",            "json"),
    "image.analyze":       ("POST", "/analyze",             "form"),

    # 코칭
    "coach.parse":         ("POST", "/coach/parse",         "json"),
    "coach.classify":      ("POST", "/coach/classify",      "json"),
    "coach.subject_count": ("POST", "/coach/subject-count", "json"),
    # 주제 되묻기. 축과 달리 사전을 못 만들어 모델이 그때그때 선택지를 낸다
    "coach.subject_ask":   ("POST", "/coach/subject-ask",   "json"),
    # 대화형 스튜디오의 한 턴. **되묻지 않는다** — 지시를 이전 프롬프트에 녹인다
    "coach.compose":       ("POST", "/coach/compose",       "json"),
    "coach.assemble":      ("POST", "/coach/assemble",      "json"),

    # 사전 — BE 가 받아서 캐시한다. 매 요청마다 큐를 타면 안 된다
    "meta.models":         ("GET",  "/models",              "params"),
    "meta.vocabulary":     ("GET",  "/vocabulary",          "params"),
    "meta.taxonomy":       ("GET",  "/coach/taxonomy",      "params"),
    "meta.dictionary":     ("GET",  "/coach/dictionary",    "params"),

    # 살아 있는지
    "ops.health":          ("GET",  "/health",              "params"),
}
