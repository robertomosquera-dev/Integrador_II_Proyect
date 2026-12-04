package com.bup.notification.unit.config;

import static org.junit.jupiter.api.Assertions.*;

import com.bup.notification.config.ResendConfig;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class ResendConfigTest {
    @Test
    void localStartupReportsResolvedPropertiesWithoutValues(CapturedOutput output) throws Exception {
        new ResendConfig().developmentConfigurationCheck("private-test-only", "Sender <test@example.test>",
                "internal-test-only", URI.create("https://api.resend.com/emails")).run(null);
        assertTrue(output.getAll().contains("resendKeyPresent=true"));
        assertTrue(output.getAll().contains("realResendEndpoint=true"));
        assertFalse(output.getAll().contains("private-test-only"));
        assertFalse(output.getAll().contains("internal-test-only"));
    }

    @Test
    void emptyDevelopmentCredentialFailsWithoutLeakingOtherValues() {
        var check = new ResendConfig().developmentConfigurationCheck("private-test-only", "sender", "",
                URI.create("https://api.resend.com/emails"));
        var error = assertThrows(IllegalStateException.class, () -> check.run(null));
        assertFalse(error.toString().contains("private-test-only"));
    }
}
