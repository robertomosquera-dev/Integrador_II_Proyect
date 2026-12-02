package com.bup.account.domain.model;

import java.util.Set;

/**
 * Estado de la Account y, a la vez, su maquina de estados: cada valor declara explicitamente a
 * que estados puede pasar.
 * <p>
 * La regla vive aqui y no en el caso de uso, para que no haya dos sitios donde consultar que
 * transiciones son validas.
 */
public enum AccountStatus {

    ACTIVE {
        @Override
        public Set<AccountStatus> allowedTransitions() {
            return Set.of(INACTIVE, SUSPENDED, CLOSED);
        }
    },

    INACTIVE {
        @Override
        public Set<AccountStatus> allowedTransitions() {
            return Set.of(ACTIVE, SUSPENDED, CLOSED);
        }
    },

    SUSPENDED {
        @Override
        public Set<AccountStatus> allowedTransitions() {
            return Set.of(ACTIVE, INACTIVE);
        }
    },

    /** Cierre definitivo: no hay vuelta atras. */
    CLOSED {
        @Override
        public Set<AccountStatus> allowedTransitions() {
            return Set.of();
        }
    };

    public abstract Set<AccountStatus> allowedTransitions();

    public boolean canTransitionTo(AccountStatus newStatus) {
        return newStatus != null && allowedTransitions().contains(newStatus);
    }


    public void validateTransitionTo(AccountStatus newStatus) {
        if (!canTransitionTo(newStatus)) {
            throw new IllegalStateException(
                    "Invalid account status transition: " + this + " -> " + newStatus);
        }
    }
}
