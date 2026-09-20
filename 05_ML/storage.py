# -*- coding: utf-8 -*-
"""MinIO — 이미지가 다니는 길.

**큐로 이미지를 보내지 않는다.** 1024x1024 PNG 한 장이 2MB 가까이 되고
base64 로 감싸면 1.37배가 된다. 그게 큐에 쌓이면 브로커 메모리가 먼저 죽는다.
메시지에는 `object_key` 만 싣고 실물은 여기로 오간다.

터널 경유라 주소가 두 개인 점에 주의한다.

    MINIO_ENDPOINT         우리가 붙는 주소.  http://127.0.0.1:9010 (터널)
    MINIO_PUBLIC_ENDPOINT  남이 붙는 주소.    BE·FE 가 실제로 여는 주소

presigned URL 은 **서명에 host 가 들어간다.** 터널 주소로 서명해 주면
받는 쪽에서 절대 안 열린다. 그래서 서명용 클라이언트를 따로 둔다.
"""
import io
import threading

import config

_LOCK = threading.Lock()
_CLIENTS = {}

def _client(endpoint: str):
    """boto3 클라이언트. 엔드포인트별로 하나씩 재사용한다."""
    with _LOCK:
        if endpoint not in _CLIENTS:
            import boto3
            from botocore.config import Config as BotoConfig
            _CLIENTS[endpoint] = boto3.client(
                "s3",
                endpoint_url=endpoint,
                aws_access_key_id=config.MINIO_ACCESS_KEY,
                aws_secret_access_key=config.MINIO_SECRET_KEY,
                region_name=config.MINIO_REGION,
                config=BotoConfig(signature_version="s3v4",
                                  connect_timeout=5, read_timeout=30,
                                  retries={"max_attempts": 2}),
            )
        return _CLIENTS[endpoint]

def configured() -> bool:
    return bool(config.MINIO_ENDPOINT and config.MINIO_ACCESS_KEY and config.MINIO_BUCKET)

def put_bytes(key: str, data: bytes, content_type: str = "image/png") -> str:
    """올리고 key 를 돌려준다."""
    if not configured():
        raise RuntimeError("MinIO 설정이 비어 있습니다 (MINIO_ENDPOINT/KEY/BUCKET)")
    _client(config.MINIO_ENDPOINT).put_object(
        Bucket=config.MINIO_BUCKET, Key=key, Body=data, ContentType=content_type)
    return key

def get_bytes(key: str) -> bytes:
    if not configured():
        raise RuntimeError("MinIO 설정이 비어 있습니다")
    obj = _client(config.MINIO_ENDPOINT).get_object(Bucket=config.MINIO_BUCKET, Key=key)
    return obj["Body"].read()

def presigned_url(key: str, expires: int = None) -> str:
    """받는 쪽이 열 수 있는 주소. PUBLIC 이 없으면 서명하지 않는다.

    터널 주소로 서명한 URL 을 돌려주면 BE 가 「받았는데 안 열린다」로 헤맨다.
    주소를 못 만들면 **빈 값을 주고 object_key 로 가져가게 하는 편이 낫다.**
    """
    if not config.MINIO_PUBLIC_ENDPOINT:
        return ""
    return _client(config.MINIO_PUBLIC_ENDPOINT).generate_presigned_url(
        "get_object",
        Params={"Bucket": config.MINIO_BUCKET, "Key": key},
        ExpiresIn=int(expires or config.PRESIGN_EXPIRE),
    )

def health() -> dict:
    """설정과 버킷 접근을 한 번에 본다. /health 가 부른다."""
    if not configured():
        return {"configured": False, "ok": False, "error": "설정 없음"}
    try:
        _client(config.MINIO_ENDPOINT).head_bucket(Bucket=config.MINIO_BUCKET)
        return {"configured": True, "ok": True, "bucket": config.MINIO_BUCKET}
    except Exception as e:
        return {"configured": True, "ok": False, "bucket": config.MINIO_BUCKET,
                "error": type(e).__name__ + ": " + str(e)[:200]}
