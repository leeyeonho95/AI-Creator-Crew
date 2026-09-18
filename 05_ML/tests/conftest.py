# -*- coding: utf-8 -*-
"""테스트 공통 준비.

**config 를 읽는 어떤 모듈보다 먼저** 실행돼야 한다. pytest 는 conftest 를
테스트 모듈보다 먼저 불러오므로 여기가 그 자리다.

전에는 test_tagging.py 안에서 환경변수를 넣었는데, 알파벳 순으로 앞서는
test_classify_verify.py 가 config 를 먼저 읽어버려 **진짜 CLIP 이 올라갔다.**
테스트가 26초 걸리고 backend 단언이 깨져서 알았다.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

os.environ["MODEL_BACKEND"] = "mock"     # 모델을 받지 않는다
os.environ.setdefault("INTERNAL_KEY", "")
