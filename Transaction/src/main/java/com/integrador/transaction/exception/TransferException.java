package com.integrador.transaction.exception;
public class TransferException extends RuntimeException {
 public enum Kind { NOT_FOUND, CONFLICT, BAD_REQUEST }
 private final Kind kind;
 public TransferException(Kind kind) { super(kind.name()); this.kind = kind; }
 public Kind kind() { return kind; }
}
