package kz.iitu.medicineplatform.api;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception,
                                                     HttpServletRequest request) {
        List<FieldError> fieldErrors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldError(error.getField(),
                        Objects.requireNonNullElse(error.getDefaultMessage(), "Invalid value")))
                .toList();
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request validation failed", request, fieldErrors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableRequest(HttpMessageNotReadableException exception,
                                                            HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST",
                "Request body is missing or contains invalid JSON", request, List.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException exception,
                                                       HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "Request parameter has an invalid value",
                request, List.of(new FieldError(exception.getName(), "Invalid value")));
    }

    // Tomcat throws this lazily, on the first getParameter() call, when the query
    // string is not valid UTF-8 (for example a client that sends cp1251 bytes).
    // It is the client's input that is broken, so it must not surface as a 500.
    @ExceptionHandler(InvalidParameterException.class)
    public ResponseEntity<ApiError> handleUndecodableParameter(InvalidParameterException exception,
                                                               HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                "Request parameters are not valid UTF-8", request, List.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> handleResourceNotFound(NoResourceFoundException exception,
                                                            HttpServletRequest request) {
        return response(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found", request, List.of());
    }

    @ExceptionHandler(kz.iitu.medicineplatform.prediction.InvalidSmilesException.class)
    public ResponseEntity<ApiError> handleInvalidSmiles(
            kz.iitu.medicineplatform.prediction.InvalidSmilesException exception, HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_SMILES", exception.getMessage(), request, List.of());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> handleStatus(ResponseStatusException exception, HttpServletRequest request) {
        HttpStatusCode status = exception.getStatusCode();
        String reason = Objects.requireNonNullElse(exception.getReason(), "Request failed");
        String code = reason.startsWith("MODEL_NOT_LOADED:") ? "MODEL_NOT_LOADED"
                : reason.startsWith("UNSUPPORTED_ACTIVITY:") ? "UNSUPPORTED_ACTIVITY"
                : "SELF_REVIEW_FORBIDDEN".equals(reason) ? "SELF_REVIEW_FORBIDDEN" : switch (status.value()) {
            case 400 -> "INVALID_REQUEST";
            case 404 -> "NOT_FOUND";
            case 409 -> "DATA_CONFLICT";
            case 429 -> "TOO_MANY_REQUESTS";
            default -> "REQUEST_FAILED";
        };
        String message = reason.replaceFirst("^(MODEL_NOT_LOADED|UNSUPPORTED_ACTIVITY):\\s*", "");
        ResponseEntity<ApiError> response = response(status, code, message, request, List.of());
        if (exception instanceof RateLimitExceededException limited) {
            return ResponseEntity.status(status)
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(limited.getRetryAfterSeconds()))
                    .body(response.getBody());
        }
        return response;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleConflict(DataIntegrityViolationException exception,
                                                   HttpServletRequest request) {
        return response(HttpStatus.CONFLICT, "DATA_CONFLICT",
                "A record with conflicting values already exists", request, List.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unhandled API exception for {} {}", request.getMethod(), request.getRequestURI(), exception);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "An unexpected server error occurred", request, List.of());
    }

    private ResponseEntity<ApiError> response(HttpStatusCode status, String code, String message,
                                              HttpServletRequest request, List<FieldError> fieldErrors) {
        ApiError body = new ApiError(OffsetDateTime.now(ZoneOffset.UTC), status.value(), code, message,
                request.getRequestURI(), fieldErrors);
        return ResponseEntity.status(status).body(body);
    }

    public record ApiError(OffsetDateTime timestamp, int status, String errorCode, String message, String path,
                           List<FieldError> fieldErrors) {
    }

    public record FieldError(String field, String message) {
    }
}
