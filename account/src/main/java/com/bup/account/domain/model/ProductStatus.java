package com.bup.account.domain.model;


import java.util.Set;

public enum ProductStatus {
    ACTIVE {
        @Override public Set<ProductStatus> allowedTransitions() { return Set.of(INACTIVE, CLOSED); }
    },
    INACTIVE {
        @Override public Set<ProductStatus> allowedTransitions() { return Set.of(ACTIVE, CLOSED); }
    },
    CLOSED {
        @Override public Set<ProductStatus> allowedTransitions() { return Set.of(); }
    };

    public abstract Set<ProductStatus> allowedTransitions();

    public void validateTransitionTo(ProductStatus target) {
        if (target == null || !allowedTransitions().contains(target)) {
            throw new IllegalStateException("Invalid product status transition: " + this + " -> " + target);
        }
    }
}
