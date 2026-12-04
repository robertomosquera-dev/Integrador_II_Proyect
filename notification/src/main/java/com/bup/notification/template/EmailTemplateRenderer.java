package com.bup.notification.template;

import com.samskivert.mustache.Mustache;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

@Component
public class EmailTemplateRenderer {

    private final Mustache.Compiler mustache;
    private final String platformName;
    private final String supportEmail;

    public EmailTemplateRenderer(
            ResourceLoader resources,
            @Value("${notification.email.platform-name:Banking Planning}") String platformName,
            @Value("${notification.email.support-email:}") String supportEmail) {
        this.mustache =
                Mustache.compiler()
                        .withLoader(
                                name ->
                                        new InputStreamReader(
                                                resources
                                                        .getResource(
                                                                "classpath:/templates/"
                                                                        + name
                                                                        + ".mustache")
                                                        .getInputStream(),
                                                StandardCharsets.UTF_8))
                        .defaultValue("")
                        .nullValue("")
                        .emptyStringIsFalse(true);
        this.platformName = platformName;
        this.supportEmail = supportEmail;
    }

    public String subject(EmailTemplate template) {
        return mustache.compile(template.subject()).execute(Map.of("platformName", platformName));
    }

    public String render(EmailTemplate template, Map<String, ?> variables) {
        Map<String, Object> model = new HashMap<>(variables);
        model.put("platformName", platformName);
        model.put("supportEmail", supportEmail);
        return mustache.loadTemplate(template.path()).execute(model);
    }
}
