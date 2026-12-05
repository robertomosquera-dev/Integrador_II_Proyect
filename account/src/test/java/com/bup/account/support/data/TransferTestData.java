package com.bup.account.support.data;

import com.bup.account.application.dto.CreditProductRequest;
import com.bup.account.application.dto.TransferRequest;

import java.math.BigDecimal;

public final class TransferTestData {
    public static final String SOURCE_NUMBER = "1111111111111111";
    public static final String SOURCE_CIP = "11111111111111111111";
    public static final String DESTINATION_NUMBER = "2222222222222222";
    public static final String DESTINATION_CIP = "22222222222222222222";

    private TransferTestData() { }

    public static TransferRequest request(String amount) {
        return request(SOURCE_NUMBER, DESTINATION_CIP, DESTINATION_NUMBER, amount);
    }

    public static TransferRequest request(String sourceNumber, String destinationCip,
                                          String destinationNumber, String amount) {
        return new TransferRequest(sourceNumber, destinationCip, destinationNumber, new BigDecimal(amount), null);
    }

    public static CreditProductRequest creditRequest(String amount) {
        return new CreditProductRequest(new BigDecimal(amount));
    }
}
