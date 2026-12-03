package com.integrador.transaction.exception;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
@RestControllerAdvice
public class TransferExceptionHandler {
 @ExceptionHandler(TransferException.class)
 public ResponseEntity<ProblemDetail> handle(TransferException failure) {
  HttpStatus status = switch(failure.kind()) {
   case NOT_FOUND -> HttpStatus.NOT_FOUND;
   case CONFLICT -> HttpStatus.CONFLICT;
   case BAD_REQUEST -> HttpStatus.BAD_REQUEST;
  };
  return ResponseEntity.status(status).body(ProblemDetail.forStatus(status));
 }
}
