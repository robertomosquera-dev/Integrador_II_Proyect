package com.bup.account.application.exception;

/** Rechazo definitivo de una orden monetaria con codigo estable para Transaction. */
public class TransferRejectionException extends RuntimeException {
    private final String code;

    public TransferRejectionException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
