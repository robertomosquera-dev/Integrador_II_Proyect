package com.bup.account.integration.controller;

import com.bup.account.config.AccountIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AccountIntegrationTest
class PublicOpenApiIT {
    @Autowired WebApplicationContext context;

    @Test
    void publicDocumentKeepsQueriesAndHidesInternalExecution() throws Exception {
        MockMvcBuilders.webAppContextSetup(context).build().perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.servers[0].url").value("/api/account"))
                .andExpect(jsonPath("$.components.securitySchemes.BearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.paths['/products/destinations/{cip}']").exists())
                .andExpect(jsonPath("$.paths['/products/{productId}/history']").exists())
                .andExpect(jsonPath("$.paths['/internal/accounts/{userId}']").doesNotExist())
                .andExpect(jsonPath("$.paths['/transfers']").doesNotExist());
    }
}
