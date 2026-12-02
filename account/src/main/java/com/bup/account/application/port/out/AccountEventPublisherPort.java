package com.bup.account.application.port.out;

import com.bup.account.application.dto.AccountStatusChangedEvent;

/**
 * Publicacion de eventos de cuenta. El caso de uso depende de esta interfaz y no de Kafka, igual
 * que depende de un puerto para la persistencia.
 */
public interface AccountEventPublisherPort {

    void publishStatusChanged(AccountStatusChangedEvent event);
}
