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
    elapsed_ms: int
    mock: bool = Field(False, description="가짜 응답이면 true")
