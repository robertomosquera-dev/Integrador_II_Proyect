package com.integrador.transaction.provider;

import com.integrador.transaction.client.DestinationProduct;

public final class AccountTestData {
    private AccountTestData() {}

    public static DestinationProduct destination(String cip, String number, String name) {
        return new DestinationProduct(cip, number, name);
    }
}
