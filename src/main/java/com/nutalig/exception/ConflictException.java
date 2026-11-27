package com.nutalig.exception;

import com.nutalig.constant.ErrorCode;
import org.springframework.http.HttpStatus;

public class ConflictException extends BaseCheckedException {
    public ConflictException(String message) {
        super(ErrorCode.INVALID_REQUEST, message, HttpStatus.CONFLICT);
    }
}
