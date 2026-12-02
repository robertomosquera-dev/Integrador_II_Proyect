package com.bup.account.application.port.in;

import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.dto.TransferResponse;

public interface TransferMoneyUseCase {

    TransferResponse transfer(String idempotencyKey, TransferRequest request);
}
