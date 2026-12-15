package com.nutalig.exception;

import com.nutalig.constant.ErrorCode;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class InvalidRequestException extends BaseCheckedException {

    public InvalidRequestException(String message) {
        this(ErrorCode.INVALID_REQUEST, message, HttpStatus.BAD_REQUEST);
    }

    /**
     * Creates a bad-request exception with the standard response status and a
     * caller-specific error code.
     */
    public InvalidRequestException(String errorCode, String message) {
        this(ErrorCode.INVALID_REQUEST, errorCode, message, HttpStatus.BAD_REQUEST);
    }

    public InvalidRequestException(String code, String message, HttpStatus httpStatus) {
        super(code, message, httpStatus);
    }

    public InvalidRequestException(String statusCode, String errorCode, String message, HttpStatus httpStatus) {
        super(statusCode, errorCode, message, httpStatus);
    }
}
