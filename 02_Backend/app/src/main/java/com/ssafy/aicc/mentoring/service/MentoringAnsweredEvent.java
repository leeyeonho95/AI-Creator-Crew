package com.ssafy.aicc.mentoring.service;

import java.math.BigInteger;

record MentoringAnsweredEvent(long threadId, BigInteger escrowRequestId) {
}
