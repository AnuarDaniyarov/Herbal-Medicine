package kz.iitu.medicineplatform.api;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A query string that is not valid UTF-8 must be a 400, not a 500. MockMvc never
 * decodes the raw query, so this needs the real embedded Tomcat: found by the
 * compose smoke run, where curl on Windows sent a Cyrillic query as cp1251.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class UndecodableParameterTest {

    @LocalServerPort
    private int port;

    @Test
    void cp1251QueryIsRejectedAsBadRequest() throws Exception {
        // "вал" in cp1251: three bytes that are not a valid UTF-8 sequence.
        HttpRequest request = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/api/search?q=%E2%E0%EB")).GET().build();

        HttpResponse<String> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        assertEquals(400, response.statusCode(), response.body());
        assertTrue(response.body().contains("INVALID_PARAMETER"), response.body());
    }
}
