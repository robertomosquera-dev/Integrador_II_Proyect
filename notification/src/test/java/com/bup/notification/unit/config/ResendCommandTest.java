package com.bup.notification.unit.config;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResendCommandTest {
    @TempDir Path root;
    private static final String LOCAL = "RESEND_API_KEY='private-test-sentinel'\n"
            + "RESEND_FROM_EMAIL='LlamaBank <notificaciones@rbcode.xyz>'\n"
            + "NOTIFICATION_TEST_RECIPIENT='recipient@example.test'\n";

    private void prepare(String javaVersion) throws Exception {
        Path script = Files.createDirectories(root.resolve("scripts")).resolve("account-e2e.sh");
        Files.copy(Path.of("../scripts/account-e2e.sh"), script);
        Path java = Files.createDirectories(root.resolve("jdk/bin")).resolve("java");
        Files.writeString(java, "#!/bin/bash\nprintf 'openjdk version \"" + javaVersion + "\"\\n' >&2\n");
        assertTrue(java.toFile().setExecutable(true));
        Path mvn = Files.createDirectories(root.resolve("notification")).resolve("mvnw");
        Files.writeString(mvn, """
                #!/bin/bash
                set -eu
                [[ "$RESEND_API_KEY" == private-test-sentinel ]] || exit 41
                [[ "$RESEND_FROM_EMAIL" == 'LlamaBank <notificaciones@rbcode.xyz>' ]] || exit 42
                [[ "$NOTIFICATION_TEST_RECIPIENT" == recipient@example.test ]] || exit 43
                [[ -z "${RESEND_URL+x}" ]] || exit 44
                [[ "$*" == *'-Dtest=RealResendAcceptanceIT test' ]] || exit 45
                printf 'technical-test-only\n'
                """);
        assertTrue(mvn.toFile().setExecutable(true));
    }

    private Result run(String mode, String optIn) throws Exception {
        var builder = new ProcessBuilder("bash", root.resolve("scripts/account-e2e.sh").toString(), mode)
                .directory(root.toFile()).redirectErrorStream(true);
        var env = builder.environment();
        for (String key : List.of("RESEND_API_KEY", "RESEND_FROM_EMAIL", "NOTIFICATION_TEST_RECIPIENT", "NOTIFICATION_ALLOW_REAL_EMAIL")) env.remove(key);
        env.put("JAVA_HOME", root.resolve("jdk").toString());
        env.put("RESEND_URL", "http://127.0.0.1:1/simulated");
        if (optIn != null) env.put("NOTIFICATION_ALLOW_REAL_EMAIL", optIn);
        var process = builder.start();
        assertTrue(process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS));
        return new Result(process.exitValue(), new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test void loadsPrivateModuleFileAndClearsSimulatedOverrideWithJava21() throws Exception {
        prepare("21.0.12");
        Files.writeString(root.resolve("notification/.env.local"), LOCAL);
        var result = run("resend", "1");
        assertEquals(0, result.exit(), result.output());
        assertEquals("technical-test-only\n", result.output());
    }

    @Test void missingRecipientFailsClearlyWithoutPrintingKey() throws Exception {
        prepare("25.0.4");
        Files.writeString(root.resolve("notification/.env.local"), LOCAL.replace("NOTIFICATION_TEST_RECIPIENT='recipient@example.test'", "NOTIFICATION_TEST_RECIPIENT=''"));
        var result = run("resend", "1");
        assertNotEquals(0, result.exit());
        assertTrue(result.output().contains("NOTIFICATION_TEST_RECIPIENT"));
        assertFalse(result.output().contains("private-test-sentinel"));
        assertFalse(result.output().contains("technical-test-only"));
    }

    @Test void optInCannotBeEnabledOnlyByTheLocalFile() throws Exception {
        prepare("25.0.4");
        Files.writeString(root.resolve("notification/.env.local"), LOCAL + "NOTIFICATION_ALLOW_REAL_EMAIL=1\n");
        Files.writeString(root.resolve("notification/mvnw"), "#!/bin/bash\nprintf 'technical-test-only\\n'\n");
        for (String optIn : Arrays.asList(null, "0")) {
            var result = run("resend", optIn);
            assertNotEquals(0, result.exit());
            assertFalse(result.output().contains("technical-test-only"));
            assertFalse(result.output().contains("private-test-sentinel"));
        }
    }

    @Test void malformedPrivateFileDoesNotExposeItsContents() throws Exception {
        prepare("21.0.12");
        Files.writeString(root.resolve("notification/.env.local"), LOCAL + "UNFINISHED='sensitive-value");
        var result = run("resend", "1");
        assertNotEquals(0, result.exit());
        assertTrue(result.output().contains("formato"));
        assertFalse(result.output().contains("private-test-sentinel"));
        assertFalse(result.output().contains("sensitive-value"));
    }

    @Test void normalRunnerDoesNotLoadNotificationSecrets() throws Exception {
        prepare("25.0.4");
        Files.writeString(root.resolve("notification/.env.local"), LOCAL);
        for (String service : List.of("account", "gateway", "Transaction")) {
            Path mvn = Files.createDirectories(root.resolve(service)).resolve("mvnw");
            Files.writeString(mvn, "#!/bin/bash\n[[ -z \"${RESEND_API_KEY+x}\" ]] || exit 46\n");
            assertTrue(mvn.toFile().setExecutable(true));
        }
        assertEquals(0, run("transaction", null).exit());
    }

    private record Result(int exit, String output) {}
}
