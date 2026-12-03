package com.integrador.transaction.http;

import com.integrador.transaction.application.*;
import com.integrador.transaction.persistence.TransferStore;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.*;
import io.swagger.v3.oas.annotations.servers.Server;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import lombok.RequiredArgsConstructor;

import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/transfers")
@RequiredArgsConstructor
@OpenAPIDefinition(
        servers = @Server(url = "/api/transaction"),
        security = @SecurityRequirement(name = "BearerAuth"))
@SecurityScheme(
        name = "BearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT")
public class TransferController {
    private final TransferCoordinator coordinator;
    private final TransferStore store;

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
        var submitted = coordinator.submit(subject(jwt), key, input, jwt.getTokenValue());
        return response(submitted.view(), submitted.created());
    }

    @GetMapping("/{transferId}")
    public TransferView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID transferId) {
        return store.get(subject(jwt), transferId);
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
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return response(coordinator.retry(subject(jwt), transferId, jwt.getTokenValue()), false);
    }

    private UUID subject(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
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
