# -*- coding: utf-8 -*-
"""인증 — backend 만 부르게 한다.

AI 서버를 별도 호스트에 두면 컨테이너 네트워크가 막아주지 않는다.
그래서 이 키가 유일한 방어선이다. **운영에서는 반드시 채운다.**
"""
from fastapi import Header, HTTPException

import config


def require_key(x_internal_key: str = Header(None)):
    if config.INTERNAL_KEY and x_internal_key != config.INTERNAL_KEY:
        raise HTTPException(401, "invalid internal key")
