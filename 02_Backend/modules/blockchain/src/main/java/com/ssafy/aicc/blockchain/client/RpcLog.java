package com.ssafy.aicc.blockchain.client;

import java.util.List;

public record RpcLog(
		String address,
		List<String> topics,
		String data
) {
}
