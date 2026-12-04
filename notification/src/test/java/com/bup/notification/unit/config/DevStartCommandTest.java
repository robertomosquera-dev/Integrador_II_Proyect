package com.bup.notification.unit.config;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DevStartCommandTest {
    @TempDir Path root;

    private void prepare(String service, String checks) throws Exception {
        Files.createDirectories(root.resolve("scripts"));
        Files.copy(Path.of("../scripts/dev-start.sh"), root.resolve("scripts/dev-start.sh"));
        Files.createDirectories(root.resolve("user_service"));
        Files.writeString(root.resolve("user_service/.env.local"), "DB_USER=dev\nDB_PASSWORD=test-only\nISSUER=test\nAUDIENCE=test\nKAFKA_BOOTSTRAP_SERVERS=localhost:9092\nACCOUNT_INTERNAL_TOKEN=account-test\nNOTIFICATION_INTERNAL_TOKEN=notification-test\n");
        Path mvn = Files.createDirectories(root.resolve(service)).resolve("mvnw");
        Files.writeString(mvn, "#!/bin/bash\nset -eu\n" + checks + "\nprintf 'configuration-ok\\n'\n");
        assertTrue(mvn.toFile().setExecutable(true));
    }

    private void run(String service) throws Exception {
        var builder = new ProcessBuilder("bash", root.resolve("scripts/dev-start.sh").toString(), service)
                .directory(Path.of("/tmp").toFile()).redirectErrorStream(true);
        builder.environment().put("EXPECTED_ROOT", root.toString());
        builder.environment().put("RESEND_API_KEY", "inherited-must-be-removed");
        builder.environment().put("RESEND_URL", "http://127.0.0.1:1/simulated");
        var process = builder.start();
        assertTrue(process.waitFor(10, TimeUnit.SECONDS));
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(0, process.exitValue(), output);
        assertEquals("configuration-ok\n", output);
    }

    @Test void accountUsesProjectPathsAndNeverReceivesResendKey() throws Exception {
        prepare("account", """
                [[ "$PWD" == "$EXPECTED_ROOT/account" ]]
                [[ "$LOCAL_PUBLIC_KEY" == "file:$EXPECTED_ROOT/user_service/keys/public.pem" ]]
                [[ "$DB_ACCOUNT_USERNAME" == dev && "$DB_ACCOUNT_PASSWORD" == test-only ]]
                [[ "$ACCOUNT_INTERNAL_TOKEN" == account-test ]]
                [[ -z "${RESEND_API_KEY+x}" && -z "${RESEND_URL+x}" ]]
                """);
        run("account");
    }

    @Test void notificationLoadsItsPrivateConfigAndClearsSimulatedEndpoint() throws Exception {
        prepare("notification", """
                [[ "$RESEND_API_KEY" == notification-test-key ]]
                [[ "$NOTIFICATION_INTERNAL_TOKEN" == notification-test ]]
                [[ -z "${RESEND_URL+x}" ]]
                [[ "$SPRING_PROFILES_ACTIVE" == dev ]]
                """);
        Files.writeString(root.resolve("notification/.env.local"), "RESEND_API_KEY=notification-test-key\nNOTIFICATION_INTERNAL_TOKEN=notification-test\nRESEND_URL=http://127.0.0.1:1/simulated\n");
        run("notification");
    }
}
