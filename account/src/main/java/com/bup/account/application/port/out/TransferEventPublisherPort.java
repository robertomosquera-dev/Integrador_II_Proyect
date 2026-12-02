package com.bup.account.application.port.out;

import com.bup.account.application.dto.TransferCompletedEvent;

/**
 * Publicacion de eventos de transferencia. El caso de uso depende de esta interfaz y no de Kafka,
 * igual que depende de un puerto para la persistencia.
 */
public interface TransferEventPublisherPort {

    void publishTransferCompleted(TransferCompletedEvent event);
}
