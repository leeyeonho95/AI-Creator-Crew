package com.ssafy.aicc.blockchain.client;

public class ChainRpcException extends RuntimeException {

	private final ChainRpcFailure failure;
	private final Integer rpcErrorCode;

	public ChainRpcException(ChainRpcFailure failure, Integer rpcErrorCode, Throwable cause) {
		super("Blockchain RPC request failed: " + failure, cause);
		this.failure = failure;
		this.rpcErrorCode = rpcErrorCode;
	}

	public ChainRpcFailure failure() {
		return failure;
	}

	public Integer rpcErrorCode() {
		return rpcErrorCode;
	}
}
