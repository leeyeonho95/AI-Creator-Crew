package com.ssafy.aicc.evaluation.application;

/**
 * 작품·프로필 사진 객체 키를 브라우저가 열 수 있는 서명 주소로 바꾸는 포트(MSA 4단계). 버킷이 비공개라 주소에 짧은 수명의
 * 서명이 붙는다. app 은 Artwork 의 발급기로, evaluation-service 는 같은 MinIO 설정으로 직접 서명한다 — 서명은 로컬
 * 계산이라 Artwork 가 멈춰도 된다.
 */
public interface ImageUrlSigner {

	String resolve(String objectKey);
}
