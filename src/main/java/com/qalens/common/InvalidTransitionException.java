package com.qalens.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** Maps to 409: the request is not allowed in the entity's current state, which is left unchanged. */
@ResponseStatus(HttpStatus.CONFLICT)
public class InvalidTransitionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public InvalidTransitionException(String message) {
        super(message);
    }
}
