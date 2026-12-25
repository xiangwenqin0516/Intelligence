package com.xwq.intelligence.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.HashMap;
import java.util.Map;

/**
 * 全局异常处理。
 * <ul>
 *   <li>BusinessException  → 业务错误(按业务码返回;同步在响应头 {@code X-Biz-Code} 透出)</li>
 *   <li>MethodArgumentNotValidException → 入参校验失败 → 400 + 字段错误</li>
 *   <li>HttpMessageNotReadableException → 请求体畸形 → 400</li>
 *   <li>HttpRequestMethodNotSupportedException → 方法不支持 → 405</li>
 *   <li>AuthenticationException → 401</li>
 *   <li>AccessDeniedException → 403</li>
 *   <li>其他 → 500,记录日志但不返回堆栈</li>
 * </ul>
 *
 * <p>修正 #10:业务码统一映射 HTTP 200 的策略会导致监控、CDN 缓存、告警失效。
 * 现保留 HTTP 200 语义(避免影响前端分页/loading 状态),但在响应头加上 {@code X-Biz-Code},
 * 让前端/监控系统可通过 header 区分业务错误与系统错误。</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    /** 响应头 key:业务码,用于前端区分错误类型、监控告警。 */
    public static final String BIZ_CODE_HEADER = "X-Biz-Code";

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException e) {
        HttpStatus status = mapStatus(e.getCode());
        return ResponseEntity.status(status)
            .header(BIZ_CODE_HEADER, String.valueOf(e.getCode()))
            .body(ApiResponse.error(e.getCode(), e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Map<String, String>>> handleValidation(MethodArgumentNotValidException e) {
        Map<String, String> errors = new HashMap<>();
        for (FieldError fe : e.getBindingResult().getFieldErrors()) {
            errors.put(fe.getField(), fe.getDefaultMessage());
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.BAD_REQUEST))
            .body(new ApiResponse<>(ErrorCode.BAD_REQUEST, "Validation failed", errors));
    }

    @ExceptionHandler({AuthenticationException.class, BadCredentialsException.class})
    public ResponseEntity<ApiResponse<Void>> handleAuth(AuthenticationException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.UNAUTHORIZED))
            .body(ApiResponse.error(ErrorCode.UNAUTHORIZED, "Unauthorized"));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.FORBIDDEN))
            .body(ApiResponse.error(ErrorCode.FORBIDDEN, "Forbidden"));
    }

    /**
     * Spring Boot 4 默认对未知路径抛 NoResourceFoundException → 落到 500。
     * 这里把它转成 404，行为更标准。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.NOT_FOUND))
            .body(ApiResponse.error(ErrorCode.NOT_FOUND, "Not found"));
    }

    /**
     * 请求体解析失败（JSON 畸形、类型不匹配等）→ 400。
     * <p>不处理的话会掉进兜底的 {@code Exception} 分支变成 500，把客户端的参数错误
     * 伪装成服务端故障，排查时极具误导性。</p>
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadable(HttpMessageNotReadableException e) {
        log.warn("Unreadable request body: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.BAD_REQUEST))
            .body(ApiResponse.error(ErrorCode.BAD_REQUEST, "Malformed request body"));
    }

    /**
     * HTTP 方法不支持（例如对只接受 POST 的接口发 GET）→ 405。
     * <p>同样不能落到兜底的 500 分支。</p>
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("Method not supported: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.BAD_REQUEST))
            .body(ApiResponse.error(ErrorCode.BAD_REQUEST, "Method not allowed"));
    }

    /**
     * M10: 以下都是客户端错误，不能掉进兜底的 500（否则排查时会把参数错误当成服务端故障）。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        log.warn("Type mismatch: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.BAD_REQUEST))
            .body(ApiResponse.error(ErrorCode.BAD_REQUEST, "Invalid parameter: " + e.getName()));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParam(MissingServletRequestParameterException e) {
        log.warn("Missing param: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.BAD_REQUEST))
            .body(ApiResponse.error(ErrorCode.BAD_REQUEST, "Missing parameter: " + e.getParameterName()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaType(HttpMediaTypeNotSupportedException e) {
        log.warn("Unsupported media type: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.BAD_REQUEST))
            .body(ApiResponse.error(ErrorCode.BAD_REQUEST, "Unsupported media type"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUpload(MaxUploadSizeExceededException e) {
        log.warn("Upload too large: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.BAD_REQUEST))
            .body(ApiResponse.error(ErrorCode.BAD_REQUEST, "File too large"));
    }

    /** 唯一约束冲突等数据完整性错误：多为客户端重复/非法数据，不是服务端故障。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleIntegrity(DataIntegrityViolationException e) {
        log.warn("Data integrity violation: {}", e.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.CONFLICT))
            .body(ApiResponse.error(ErrorCode.CONFLICT, "Data conflict"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleAny(Exception e) {
        log.error("Unhandled exception", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .header(BIZ_CODE_HEADER, String.valueOf(ErrorCode.INTERNAL))
            .body(ApiResponse.error(ErrorCode.INTERNAL, "Internal error"));
    }

    private static HttpStatus mapStatus(int code) {
        if (code >= 1000) {
            // 业务错误默认按 200 返回,业务码体现语义(同时通过 X-Biz-Code 响应头暴露)
            return HttpStatus.OK;
        }
        return switch (code) {
            case ErrorCode.BAD_REQUEST -> HttpStatus.BAD_REQUEST;
            case ErrorCode.UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case ErrorCode.FORBIDDEN -> HttpStatus.FORBIDDEN;
            case ErrorCode.NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ErrorCode.CONFLICT -> HttpStatus.CONFLICT;
            case ErrorCode.LOCKED -> HttpStatus.LOCKED;
            default -> HttpStatus.OK;
        };
    }
}
