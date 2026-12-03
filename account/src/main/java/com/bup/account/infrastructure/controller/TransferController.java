package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.dto.TransferResponse;
import com.bup.account.application.port.in.TransferMoneyUseCase;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;


@io.swagger.v3.oas.annotations.Hidden
@RestController
@RequestMapping("/transfers")
@RequiredArgsConstructor
public class TransferController {

    private final TransferMoneyUseCase transferMoneyUseCase;

    @PostMapping
    public ResponseEntity<TransferResponse> transfer(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                                        @Valid @RequestBody TransferRequest request) {
        return ResponseEntity.ok(transferMoneyUseCase.transfer(idempotencyKey, request));
    }
}
