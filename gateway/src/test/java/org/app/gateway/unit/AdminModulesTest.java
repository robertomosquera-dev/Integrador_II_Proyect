package org.app.gateway.unit;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class AdminModulesTest {
    @Test void frontendContractsWithoutBuildTools() throws Exception {
        var process=new ProcessBuilder("node","--test","src/test/js/admin.test.mjs", "src/test/js/realtime.test.mjs").redirectErrorStream(true).start();
        assertTrue(process.waitFor(30,TimeUnit.SECONDS),"Node tests timed out");
        String result=new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
        assertEquals(0,process.exitValue(),result);
    }
}
