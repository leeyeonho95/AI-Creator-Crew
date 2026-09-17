# -*- coding: utf-8 -*-
"""응답 스키마.

전달 방식(동기/비동기)이 아직 미정이라 **결과 본문(AnalysisResult)과 그것을 감싸는
껍데기를 분리**해 두었다. 비동기로 정해지면 잡 조회 엔드포인트를 덧붙이고
result 에 같은 객체를 넣으면 된다. 안쪽은 한 글자도 안 바뀐다.

    동기   응답 본문            = AnalysisResult
    비동기 GET /jobs/{id} 본문  = { "status":"done", "result": AnalysisResult }
"""
from typing import Dict, List, Optional

from pydantic import BaseModel, Field

from config import SCHEMA_VERSION


class Tag(BaseModel):
    code: str = Field(..., description="어휘 목록 안의 코드. 닫힌 집합이다")
    confidence: float = Field(..., ge=0, le=1)
    # 하위 태그면 상위 코드. 「동물」로 분류되면 「고양이」가 **같은 배열에 나란히**
    # 들어오고, 이 값으로 어디에 붙은 건지 알 수 있다.
    # 코드에도 계층이 담겨 있다 — subject-4-2 의 상위는 subject-4 다.
    #
    # 중첩(sub) 대신 평평하게 두는 이유: BE 는 ArtworkTag 에 **행으로** 저장하고
    # 화면도 같은 자격으로 보여준다. 중첩이면 양쪽에서 펼치는 코드가 한 번씩 더 든다.
    parent: Optional[str] = None


class Tagging(BaseModel):
    status: str = Field(..., description="ok | failed")
    error: Optional[str] = None


class Moderation(BaseModel):
    status: str = Field(..., description="ok | failed")
    decision: str = Field(..., description="allow | review | block")
    scores: Dict[str, float] = {}
    flags: List[str] = []
    error: Optional[str] = None


class AnalysisResult(BaseModel):
    schema_version: str = SCHEMA_VERSION
    artwork_id: Optional[str] = None
    tags: Dict[str, List[Tag]]
    tagging: Tagging
    moderation: Moderation
    model: Dict[str, str]
    # VLM 이 낸 **사전 밖** 태그. 코드가 없어 필터·매칭에는 못 쓰고 검색에만 쓴다.
    # 자주 나오면 사전에 넣을 후보다 — 손으로 짜내는 것보다 데이터가 알려주는 게 낫다
    free_tags: List[str] = []
    elapsed_ms: int
    mock: bool = Field(False, description="가짜 응답이면 true")
