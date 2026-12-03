package com.integrador.transaction.client;

/** Public destination contract of Account GET /products/destinations/{cip}. */
public record DestinationProduct(String cip, String destinationAccountNumber, String ownerFullName) {}
