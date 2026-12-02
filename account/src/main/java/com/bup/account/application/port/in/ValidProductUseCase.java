package com.bup.account.application.port.in;

import com.bup.account.application.dto.ValidProductRequest;

public interface ValidProductUseCase {
    boolean validProduct(ValidProductRequest request);
}
