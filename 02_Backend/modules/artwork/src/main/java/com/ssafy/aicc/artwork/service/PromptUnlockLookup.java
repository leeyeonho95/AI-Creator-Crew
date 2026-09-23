package com.ssafy.aicc.artwork.service;

/**
 * 이 사람이 이 작품의 프롬프트 열람권을 샀나.
 *
 * <p><b>왜 포트인가.</b> 구매 기록은 체인을 읽어야 만들어지는데 체인 클라이언트는 app 에 있다.
 * 이 모듈은 「샀나?」만 알면 되므로 그 한 줄만 내다본다.
 *
 * <p>없으면(구현이 안 붙었으면) <b>안 산 것으로 본다</b> — 모르는 것을 샀다고 치면
 * 돈을 안 낸 사람이 본문을 본다.
 */
public interface PromptUnlockLookup {

	boolean unlocked(long viewerId, long artworkId);
}
