package com.bup.account.application.port.in;

import com.bup.account.application.dto.DestinationProductResponse;

public interface FindDestinationProductUseCase {

    DestinationProductResponse findDestinationByCip(String cip);
}
