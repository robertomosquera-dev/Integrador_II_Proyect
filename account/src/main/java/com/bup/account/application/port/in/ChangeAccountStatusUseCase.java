package com.bup.account.application.port.in;

import com.bup.account.application.dto.StatusChangeResponse;
import com.bup.account.application.dto.UpdateAccountStatusRequest;

import java.util.UUID;

/**
 * Cambio voluntario de estado de la cuenta del propietario. Las transiciones de dominio
 * se validan en {@code AccountStatus}.
 */
public interface ChangeAccountStatusUseCase {

    StatusChangeResponse changeStatusInactiveByUser(UUID accountId, UpdateAccountStatusRequest request);

    StatusChangeResponse changeStatusByAdmin(UUID userId, UUID accountId, String email,
                                            UpdateAccountStatusRequest request);
}
