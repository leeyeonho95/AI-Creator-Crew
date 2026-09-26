package com.ssafy.aicc.common.error;

import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.web.client.RestClientResponseException;

/**
 * 서비스 사이 전달이 "업무상 영구 거절"인지 가린다. 상태 코드만으로는 판단하지 않는다 — 수신 경로가 아직 없거나 배포 중이면
 * 404·400 이 날 수 있고, 그건 기다리면 풀린다. <b>받는 쪽이 공통 오류 본문으로 준 구체적인 코드가 목록에 있을 때만</b> 영구다.
 * 그 밖(404 전부, 목록에 없는 코드, 본문이 공통 오류 모양이 아닌 것)은 다시 보낸다.
 */
public final class PermanentRejections {

	private static final Pattern CODE = Pattern.compile("\"code\"\\s*:\\s*\"([A-Z_]+)\"");

	private PermanentRejections() {
	}

	/**
	 * @param permanent 상태 코드마다 영구 거절로 확인된 오류 코드
	 */
	public static boolean isPermanent(RestClientResponseException rejected, Map<Integer, Set<String>> permanent) {
		Set<String> codes = permanent.get(rejected.getStatusCode().value());
		if (codes == null) {
			return false;
		}
		Matcher matcher = CODE.matcher(rejected.getResponseBodyAsString());
		return matcher.find() && codes.contains(matcher.group(1));
	}

	/** 오류 본문의 코드. 공통 오류 모양이 아니면 null */
	public static String code(RestClientResponseException rejected) {
		Matcher matcher = CODE.matcher(rejected.getResponseBodyAsString());
		return matcher.find() ? matcher.group(1) : null;
	}
}
