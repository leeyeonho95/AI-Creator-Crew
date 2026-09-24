package com.ssafy.aicc.mentoring.port;

/** 저장된 오브젝트 키를 서명된 주소로 푼다. 주소는 만료되므로 응답할 때마다 푼다 */
public interface MentoringImageUrls {

	/** @return 키가 비어 있으면 null */
	String resolve(String objectKey);
}
