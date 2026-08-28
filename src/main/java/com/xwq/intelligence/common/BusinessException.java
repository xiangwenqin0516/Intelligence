package com.xwq.intelligence.common;

import lombok.Getter;

/**
 * 业务异常。Service/Controller 抛出后由 GlobalExceptionHandler 统一处理。
 */
@Getter
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public BusinessException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

}
