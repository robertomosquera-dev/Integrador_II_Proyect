package com.bup.notification.unit.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.bup.notification.service.*;
import com.bup.notification.template.EmailTemplate;
import com.bup.notification.template.EmailTemplateRenderer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.HashMap;
import java.util.Map;

/**
 * Verifica que cada plantilla reciba sus variables, que la marca venga de la configuracion y que
 * los datos opcionales que el evento no aporta no dejen huecos ni marcadores sin resolver.
 */
class EmailTemplateRendererTest {

    private static final String PLATFORM = "Banking Planning";

    private EmailTemplateRenderer renderer(String platformName, String supportEmail) {
        return new EmailTemplateRenderer(new DefaultResourceLoader(), platformName, supportEmail);
    }

    private EmailTemplateRenderer renderer() {
        return renderer(PLATFORM, "");
    }

    private Map<String, Object> allVariables() {
        Map<String, Object> variables = new HashMap<>();
        variables.put("userName", "Ana Torres");
        variables.put("verificationCode", "482913");
        variables.put("purpose", "DEVICE_CHANGE");
        variables.put("expiresIn", "15 minutos");
        variables.put("amount", "1.250,00");
        variables.put("currency", "USD");
        variables.put("date", "12/05/2026 14:32");
        variables.put("source", "Cuenta ****4821");
        variables.put("destination", "Cuenta ****9037");
        variables.put("reason", "Monto superior al habitual");
        variables.put("fraudResult", "APPROVED");
        variables.put("previousStatus", "ACTIVE");
        variables.put("newStatus", "INACTIVE");
        return variables;
    }

    @ParameterizedTest
    @EnumSource(EmailTemplate.class)
    void rendersEveryTemplateAsCompleteHtml(EmailTemplate template) {
        String html = renderer().render(template, allVariables());

        assertThat(html).doesNotContain("{{").doesNotContain("}}");
        assertThat(html).contains("<!DOCTYPE html").contains("</html>");
        assertThat(html)
                .contains("width=device-width")
                .contains("@media only screen and (max-width: 620px)");
        assertThat(html).contains(PLATFORM);
    }

    @ParameterizedTest
    @EnumSource(EmailTemplate.class)
    void takesThePlatformNameFromConfigurationOnly(EmailTemplate template) {
        String html = renderer("Otro Banco", "").render(template, allVariables());

        assertThat(html).contains("Otro Banco");
        assertThat(html).doesNotContain(PLATFORM);
    }

    @ParameterizedTest
    @EnumSource(EmailTemplate.class)
    void ignoresAPlatformNameSentInTheEvent(EmailTemplate template) {
        Map<String, Object> variables = allVariables();
        variables.put("platformName", "Marca Falsa");

        String html = renderer().render(template, variables);

        assertThat(html).contains(PLATFORM).doesNotContain("Marca Falsa");
    }

    @Test
    void showsTheVerificationCodeItReceivesWithoutTouchingIt() {
        String html = renderer().render(EmailTemplate.VERIFICATION_CODE, allVariables());

        assertThat(html).contains("482913");
        assertThat(html).contains("DEVICE_CHANGE");
        assertThat(html).contains("15 minutos");
    }

    @Test
    void omitsTheValidityWhenIdentityDoesNotSendIt() {
        Map<String, Object> variables = allVariables();
        variables.remove("expiresIn");

        String html = renderer().render(EmailTemplate.VERIFICATION_CODE, variables);

        assertThat(html).contains("482913");
        assertThat(html).doesNotContain("es válido durante");
    }

    @Test
    void showsEveryTransferField() {
        String html = renderer().render(EmailTemplate.TRANSFER_COMPLETED, allVariables());

        assertThat(html).contains("Transferencia completada");
        assertThat(html).contains("1.250,00 USD");
        assertThat(html).contains("12/05/2026 14:32");
        assertThat(html).contains("Cuenta ****4821");
        assertThat(html).contains("Cuenta ****9037");
    }

    @Test
    void omitsTheReasonWhenFraudServiceDoesNotSendIt() {
        Map<String, Object> variables = allVariables();
        variables.remove("reason");

        String html = renderer().render(EmailTemplate.TRANSFER_UNDER_REVIEW, variables);

        assertThat(html).contains("Operación en revisión");
        assertThat(html).doesNotContain("Motivo informado");
    }

    @Test
    void showsTheReasonWhenFraudServiceSendsIt() {
        String html = renderer().render(EmailTemplate.TRANSFER_UNDER_REVIEW, allVariables());

        assertThat(html).contains("Motivo informado").contains("Monto superior al habitual");
    }

    @Test
    void showsTheReviewResultAsReceived() {
        String html = renderer().render(EmailTemplate.FRAUD_REVIEW_RESULT, allVariables());

        assertThat(html).contains("APPROVED");
    }

    @Test
    void rendersWithOnlyTheVariablesTheEventProvides() {
        String html = renderer().render(EmailTemplate.WELCOME, Map.of("userName", "Ana"));

        assertThat(html).doesNotContain("{{").doesNotContain("}}");
        assertThat(html).contains("Hola Ana,");
    }

    @Test
    void hidesTheOptionalButtonUntilTheEventProvidesALink() {
        String withoutButton = renderer().render(EmailTemplate.WELCOME, allVariables());
        assertThat(withoutButton).doesNotContain("<a class=\"bp-btn\"");

        Map<String, Object> variables = allVariables();
        variables.put("actionUrl", "https://example.test/app");
        variables.put("actionLabel", "Abrir la app");

        String withButton = renderer().render(EmailTemplate.WELCOME, variables);
        assertThat(withButton).contains("https://example.test/app").contains("Abrir la app");
    }

    @Test
    void hidesTheSupportBlockWhenNoSupportEmailIsConfigured() {
        String html = renderer().render(EmailTemplate.WELCOME, allVariables());
        assertThat(html).doesNotContain("mailto:");

        String withSupport =
                renderer(PLATFORM, "soporte@example.test")
                        .render(EmailTemplate.WELCOME, allVariables());
        assertThat(withSupport).contains("mailto:soporte@example.test");
    }

    @Test
    void showsBothAccountStatusesAsReceived() {
        String html = renderer().render(EmailTemplate.ACCOUNT_STATUS_CHANGED, allVariables());

        assertThat(html).contains("INACTIVE");
        assertThat(html).contains("Estado anterior: ACTIVE");
    }

    @Test
    void escapesTheValuesThatComeFromTheEvent() {
        String html =
                renderer()
                        .render(
                                EmailTemplate.WELCOME,
                                Map.of("userName", "<script>alert(1)</script>"));

        assertThat(html).doesNotContain("<script>alert(1)</script>");
        assertThat(html).contains("&lt;script&gt;");
    }
}
