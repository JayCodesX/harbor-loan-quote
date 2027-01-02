package com.jaycodesx.mortgage.pricing.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Turns a rejected admin request into a 400 with the reason in the body.
 *
 * <p>The services report a bad request as an {@link IllegalArgumentException} whose message
 * lists every problem. Left alone that would reach the caller as a bare 500. The admin
 * controllers run their service call through {@link #call(Supplier)} so the admin console gets
 * the message and can show it next to the form.
 */
@RestControllerAdvice(basePackageClasses = AdminRequests.class)
public class AdminRequests {

    /** A request the service refused, with the reason to show the admin. */
    public static class RejectedException extends RuntimeException {
        public RejectedException(String message) {
            super(message);
        }
    }

    public static <T> T call(Supplier<T> serviceCall) {
        try {
            return serviceCall.get();
        } catch (IllegalArgumentException ex) {
            throw new RejectedException(ex.getMessage());
        }
    }

    @ExceptionHandler(RejectedException.class)
    public ResponseEntity<Map<String, String>> rejected(RejectedException ex) {
        HttpStatus status = ex.getMessage() != null && ex.getMessage().endsWith("not found")
                ? HttpStatus.NOT_FOUND
                : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).body(Map.of("message", String.valueOf(ex.getMessage())));
    }
}
