package com.ssafy.aicc.common.error;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler(BusinessException.class)
	public ResponseEntity<ApiErrorResponse> handleBusinessException(BusinessException exception) {
		ErrorCode errorCode = exception.errorCode();
		return response(errorCode, exception.getMessage(), List.of(), exception.details());
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ApiErrorResponse> handleMethodArgumentNotValid(MethodArgumentNotValidException exception) {
		List<FieldViolation> fields = exception.getBindingResult().getFieldErrors().stream()
				.sorted(Comparator.comparing(FieldError::getField))
				.map(error -> new FieldViolation(error.getField(), safeReason(error.getDefaultMessage())))
				.toList();
		return response(CommonErrorCode.VALIDATION_FAILED, fields);
	}

	@ExceptionHandler(HandlerMethodValidationException.class)
	public ResponseEntity<ApiErrorResponse> handleHandlerMethodValidation(HandlerMethodValidationException exception) {
		List<FieldViolation> fields = exception.getParameterValidationResults().stream()
				.flatMap(result -> result.getResolvableErrors().stream()
						.map(error -> new FieldViolation(
								result.getMethodParameter().getParameterName(),
								safeReason(error.getDefaultMessage())
						)))
				.sorted(Comparator.comparing(FieldViolation::field, Comparator.nullsLast(String::compareTo)))
				.toList();
		return response(CommonErrorCode.VALIDATION_FAILED, fields);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	public ResponseEntity<ApiErrorResponse> handleConstraintViolation(ConstraintViolationException exception) {
		List<FieldViolation> fields = exception.getConstraintViolations().stream()
				.map(violation -> new FieldViolation(
						violation.getPropertyPath().toString(),
						safeReason(violation.getMessage())
				))
				.sorted(Comparator.comparing(FieldViolation::field))
				.toList();
		return response(CommonErrorCode.VALIDATION_FAILED, fields);
	}

	@ExceptionHandler({
			HttpMessageNotReadableException.class,
			MethodArgumentTypeMismatchException.class,
			MissingServletRequestParameterException.class
	})
	public ResponseEntity<ApiErrorResponse> handleInvalidRequest(Exception exception) {
		return response(CommonErrorCode.INVALID_REQUEST);
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	public ResponseEntity<ApiErrorResponse> handleMethodNotAllowed(HttpRequestMethodNotSupportedException exception) {
		return response(CommonErrorCode.METHOD_NOT_ALLOWED);
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ApiErrorResponse> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException exception) {
		return response(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE);
	}

	@ExceptionHandler(NoResourceFoundException.class)
	public ResponseEntity<ApiErrorResponse> handleNoResourceFound(NoResourceFoundException exception) {
		return response(CommonErrorCode.RESOURCE_NOT_FOUND);
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiErrorResponse> handleUnexpectedException(Exception exception) {
		String traceId = newTraceId();
		log.error("Unexpected server error. traceId={}", traceId, exception);
		return ResponseEntity.status(CommonErrorCode.INTERNAL_SERVER_ERROR.status())
				.body(ApiErrorResponse.of(CommonErrorCode.INTERNAL_SERVER_ERROR, traceId));
	}

	private ResponseEntity<ApiErrorResponse> response(ErrorCode errorCode) {
		return response(errorCode, errorCode.message(), List.of(), null);
	}

	private ResponseEntity<ApiErrorResponse> response(ErrorCode errorCode, List<FieldViolation> fields) {
		return response(errorCode, errorCode.message(), fields, null);
	}

	private ResponseEntity<ApiErrorResponse> response(
			ErrorCode errorCode,
			String message,
			List<FieldViolation> fields,
			ErrorDetails details
	) {
		return ResponseEntity.status(errorCode.status())
				.body(ApiErrorResponse.of(errorCode, message, newTraceId(), fields, details));
	}

	private String safeReason(String reason) {
		return reason == null ? "요청 값이 올바르지 않습니다." : reason;
	}

	private String newTraceId() {
		return UUID.randomUUID().toString();
	}
}
