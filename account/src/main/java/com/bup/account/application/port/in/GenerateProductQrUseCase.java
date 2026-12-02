package com.bup.account.application.port.in;

public interface GenerateProductQrUseCase {

    byte[] generateQr(String cip);
}
