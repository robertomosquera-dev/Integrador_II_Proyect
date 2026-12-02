package com.bup.account.infrastructure.utils;

import java.util.concurrent.ThreadLocalRandom;

public class CodeGenerator {
    public static String generateRandomNumberString(int length) {
        StringBuilder builder = new StringBuilder();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < length; i++) {
            builder.append(random.nextInt(0, 10));
        }
        return builder.toString();
    }
}
