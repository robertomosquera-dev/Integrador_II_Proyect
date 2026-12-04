package com.bup.account.integration.controller;

import static org.junit.jupiter.api.Assertions.*;
import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.support.security.TestAuth;
import java.net.URI;
import java.net.http.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@AccountIntegrationTest
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties="account.sandbox-credit.enabled=false")
class SandboxCreditDisabledIT {
    @LocalServerPort int port;
    int credit(String token) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/admin/products/"+UUID.randomUUID()+"/credit"))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString("{\"amount\":1}"));
        if(token!=null)request.header("Authorization","Bearer "+token);
        return HttpClient.newHttpClient().send(request.build(),HttpResponse.BodyHandlers.discarding()).statusCode();
    }
    @Test void disabledEndpointRetains404AfterErrorDispatch() throws Exception {
        assertEquals(404,credit(TestAuth.token(TestAuth.ADMIN,true)));
    }
    @Test void errorRenderingDoesNotOpenProtectedApis() throws Exception {
        assertEquals(401,credit(null));
        assertEquals(403,credit(TestAuth.token(UUID.randomUUID(),false)));
    }
}
