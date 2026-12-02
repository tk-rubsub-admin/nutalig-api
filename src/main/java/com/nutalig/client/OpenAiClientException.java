package com.nutalig.client;

import lombok.Getter;

@Getter
public class OpenAiClientException extends RuntimeException {
    private final Integer httpStatus;

    public OpenAiClientException(Integer httpStatus, String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
    }
}
