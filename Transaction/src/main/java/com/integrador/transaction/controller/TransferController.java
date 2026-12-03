package com.integrador.transaction.controller;

import com.integrador.transaction.dto.*;
import com.integrador.transaction.service.TransferService;
import com.integrador.transaction.security.TransferPrincipal;
import com.integrador.transaction.exception.TransferException;

import io.swagger.v3.oas.annotations.responses.ApiResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import lombok.RequiredArgsConstructor;

import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.UUID;
import java.util.List;

@RestController
@RequestMapping("/transfers")
@RequiredArgsConstructor
public class TransferController {
    private final TransferService coordinator;

    @ApiResponse(
            responseCode = "201",
            description = "Nueva solicitud completada",
            useReturnTypeSchema = true)
    @ApiResponse(
            responseCode = "200",
            description = "Replay de una solicitud completada",
            useReturnTypeSchema = true)
    @ApiResponse(
            responseCode = "202",
            description = "Solicitud pendiente de confirmación",
            useReturnTypeSchema = true)
    @ApiResponse(
            responseCode = "409",
            description = "Solicitud rechazada o conflicto de clave con otros datos")
    @PostMapping
    public ResponseEntity<TransferView> submit(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 64) String key,
            @Valid @RequestBody TransferInput input) {
        var submitted = coordinator.submit(TransferPrincipal.subject(jwt), key, input, jwt.getTokenValue());
        return response(submitted.view(), submitted.created());
    }

    @ApiResponse(responseCode = "200", description = "Destinatarios recientes del usuario", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Límite fuera del rango 1 a 20")
    @GetMapping("/recipients/recent")
    public List<RecentRecipient> recentRecipients(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "10") @Min(1) @Max(20) int limit) {
        return coordinator.recentRecipients(TransferPrincipal.subject(jwt), limit, jwt.getTokenValue());
    }

    @GetMapping("/{transferId}")
    public TransferView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID transferId) {
        return coordinator.get(TransferPrincipal.subject(jwt), transferId);
    }

    @ApiResponse(
            responseCode = "200",
            description = "Solicitud completada",
            useReturnTypeSchema = true)
    @ApiResponse(
            responseCode = "202",
            description = "Solicitud pendiente de confirmación",
            useReturnTypeSchema = true)
    @ApiResponse(
            responseCode = "409",
            description = "Solicitud rechazada",
            useReturnTypeSchema = true)
    @PostMapping("/{transferId}/retry")
    public ResponseEntity<TransferView> retry(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID transferId,
            HttpServletRequest request)
            throws IOException {
        if (request.getInputStream().read() != -1)
            throw new TransferException(TransferException.Kind.BAD_REQUEST);
        return response(coordinator.retry(TransferPrincipal.subject(jwt), transferId, jwt.getTokenValue()), false);
    }

    private ResponseEntity<TransferView> response(TransferView view, boolean created) {
        var status =
                switch (view.status()) {
                    case PENDING -> HttpStatus.ACCEPTED;
                    case COMPLETED -> created ? HttpStatus.CREATED : HttpStatus.OK;
                    case REJECTED -> HttpStatus.CONFLICT;
                };
        return ResponseEntity.status(status).body(view);
    }
}
