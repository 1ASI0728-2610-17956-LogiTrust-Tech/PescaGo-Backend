package pe.upc.pescagobackend.documentreview.infrastructure.extraction;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction.DocumentExtractionException;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;
import pe.upc.pescagobackend.documentreview.domain.model.valueobjects.ExtractedField;

import java.net.SocketTimeoutException;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GeminiDocumentExtractionAdapterTest {

    private static final String ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent";
    private static final byte[] PDF = "%PDF-1.7 test".getBytes();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private MockRestServiceServer server;

    private GeminiDocumentExtractionAdapter adapter() {
        var builder = GeminiDocumentExtractionAdapter.applyAuthHeader(RestClient.builder(), "test-gemini-key");
        server = MockRestServiceServer.bindTo(builder).build();
        return new GeminiDocumentExtractionAdapter(builder.build(), MAPPER, "test-gemini-key",
                "gemini-3.8-flash", "https://generativelanguage.googleapis.com/");
    }

    private static String candidate(String answerJson) throws Exception {
        var text = MAPPER.writeValueAsString(answerJson);
        return """
                {"candidates":[{"content":{"role":"model","parts":[{"text":%s}]},"finishReason":"STOP"}]}
                """.formatted(text);
    }

    @Test
    void sendsFileInlineWithJsonSchemaAndApiKeyHeader() throws Exception {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-gemini-key"))
                .andExpect(jsonPath("$.contents[0].parts[0].inline_data.mime_type").value("application/pdf"))
                .andExpect(jsonPath("$.contents[0].parts[0].inline_data.data").value(Base64.getEncoder().encodeToString(PDF)))
                .andExpect(jsonPath("$.contents[0].parts[1].text").value(org.hamcrest.Matchers.containsString("SOAT")))
                .andExpect(jsonPath("$.generationConfig.responseFormat.text.mimeType").value("APPLICATION_JSON"))
                .andExpect(jsonPath("$.generationConfig.responseFormat.text.schema.properties.fields.items.properties.key.enum[0]").value("plate"))
                .andRespond(withSuccess(candidate("""
                        {"legible":true,"documentTypeMatches":true,"reason":null,"fields":[
                          {"key":"plate","value":"ABC-123","confidence":0.97},
                          {"key":"validTo","value":"2027-03-31","confidence":0.9}]}
                        """), MediaType.APPLICATION_JSON));

        var result = adapter.extract(DocumentType.SOAT, PDF, "application/pdf");

        server.verify();
        assertThat(result.fields()).extracting(ExtractedField::getFieldKey).containsExactly("plate", "validTo");
        assertThat(result.fields().get(0).getExtractedValue()).isEqualTo("ABC-123");
        assertThat(result.metadata().getExtractionEngine()).isEqualTo("gemini");
        assertThat(result.metadata().getExtractionModel()).isEqualTo("gemini-3.8-flash");
        assertThat(result.documentTypeMatches()).isTrue();
    }

    @Test
    void dropsUnknownAndDuplicatedKeysAndClampsConfidence() throws Exception {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(candidate("""
                {"legible":true,"documentTypeMatches":true,"fields":[
                  {"key":"plate","value":"  ABC-123  ","confidence":1.7},
                  {"key":"plate","value":"OTRA","confidence":0.5},
                  {"key":"password","value":"x","confidence":0.9},
                  {"key":"insurer","value":null,"confidence":-3}]}
                """), MediaType.APPLICATION_JSON));

        var fields = adapter.extract(DocumentType.SOAT, PDF, "application/pdf").fields();

        assertThat(fields).extracting(ExtractedField::getFieldKey).containsExactly("plate", "insurer");
        assertThat(fields.get(0).getExtractedValue()).isEqualTo("ABC-123");
        assertThat(fields.get(0).getConfidence()).isEqualTo(1.0);
        assertThat(fields.get(1).getExtractedValue()).isNull();
        assertThat(fields.get(1).getConfidence()).isEqualTo(0.0);
    }

    @Test
    void wrongDocumentTypeIsReportedNotThrown() throws Exception {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(candidate("""
                {"legible":true,"documentTypeMatches":false,"reason":"Es un DNI","fields":[]}
                """), MediaType.APPLICATION_JSON));

        assertThat(adapter.extract(DocumentType.SOAT, PDF, "application/pdf").documentTypeMatches()).isFalse();
    }

    @Test
    void illegibleDocumentThrowsWithReason() throws Exception {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(candidate("""
                {"legible":false,"documentTypeMatches":true,"reason":"La foto está borrosa","fields":[]}
                """), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adapter.extract(DocumentType.SOAT, PDF, "application/pdf"))
                .isInstanceOf(DocumentExtractionException.class)
                .hasMessageContaining("La foto está borrosa");
    }

    @Test
    void acceptsAnswerWrappedInMarkdownFences() throws Exception {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(candidate("""
                ```json
                {"legible":true,"documentTypeMatches":true,"fields":[{"key":"category","value":"A-IIb","confidence":0.8}]}
                ```
                """), MediaType.APPLICATION_JSON));

        assertThat(adapter.extract(DocumentType.DRIVER_LICENSE, PDF, "application/pdf").fields()).hasSize(1);
    }

    @Test
    void ignoresThoughtPartsAndJoinsTextParts() {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess("""
                {"candidates":[{"content":{"parts":[
                  {"text":"pensando...","thought":true},
                  {"text":"{\\"legible\\":true,\\"documentTypeMatches\\":true,"},
                  {"text":"\\"fields\\":[{\\"key\\":\\"issuer\\",\\"value\\":\\"SANIPES\\",\\"confidence\\":0.9}]}"}]}}]}
                """, MediaType.APPLICATION_JSON));

        var fields = adapter.extract(DocumentType.SANITARY_CERTIFICATE, PDF, "application/pdf").fields();

        assertThat(fields).extracting(ExtractedField::getExtractedValue).containsExactly("SANIPES");
    }

    @Test
    void providerErrorsBecomeExtractionExceptionsWithoutTheKey() {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> adapter.extract(DocumentType.SOAT, PDF, "application/pdf"))
                .isInstanceOf(DocumentExtractionException.class)
                .hasMessageContaining("429")
                .hasMessageNotContaining("test-gemini-key");
    }

    @Test
    void readTimeoutBecomesExtractionExceptionInsteadOfServerError() {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(request -> {
            throw new SocketTimeoutException("Read timed out");
        });

        assertThatThrownBy(() -> adapter.extract(DocumentType.SOAT, PDF, "application/pdf"))
                .isInstanceOf(DocumentExtractionException.class)
                .hasMessageContaining("tiempo de espera agotado");
    }

    @Test
    void sendsLowThinkingLevelByDefault() throws Exception {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT))
                .andExpect(jsonPath("$.generationConfig.thinkingConfig.thinkingLevel").value("LOW"))
                .andRespond(withSuccess(candidate("""
                        {"legible":true,"documentTypeMatches":true,"fields":[{"key":"plate","value":"ABC-123","confidence":0.9}]}
                        """), MediaType.APPLICATION_JSON));

        adapter.extract(DocumentType.SOAT, PDF, "application/pdf");
        server.verify();
    }

    @Test
    void blankThinkingLevelOmitsThinkingConfigAndInvalidOneFailsFast() throws Exception {
        var builder = GeminiDocumentExtractionAdapter.applyAuthHeader(RestClient.builder(), "test-gemini-key");
        var mock = MockRestServiceServer.bindTo(builder).build();
        var adapter = new GeminiDocumentExtractionAdapter(builder.build(), MAPPER, "test-gemini-key",
                "gemini-3.8-flash", "https://generativelanguage.googleapis.com", " ");
        mock.expect(requestTo(ENDPOINT))
                .andExpect(jsonPath("$.generationConfig.thinkingConfig").doesNotExist())
                .andRespond(withSuccess(candidate("""
                        {"legible":true,"documentTypeMatches":true,"fields":[{"key":"plate","value":"ABC-123","confidence":0.9}]}
                        """), MediaType.APPLICATION_JSON));
        adapter.extract(DocumentType.SOAT, PDF, "application/pdf");
        mock.verify();

        assertThatThrownBy(() -> new GeminiDocumentExtractionAdapter(RestClient.create(), MAPPER, "test-gemini-key",
                "gemini-3.8-flash", "https://generativelanguage.googleapis.com", "turbo"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GEMINI_THINKING_LEVEL");
    }

    @Test
    void blockedOrMalformedAnswersBecomeExtractionExceptions() throws Exception {
        var adapter = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(
                "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> adapter.extract(DocumentType.SOAT, PDF, "application/pdf"))
                .isInstanceOf(DocumentExtractionException.class);

        var second = adapter();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(candidate("esto no es json"), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> second.extract(DocumentType.SOAT, PDF, "application/pdf"))
                .isInstanceOf(DocumentExtractionException.class);
    }

    @Test
    void promptTreatsDocumentTextAsDataAndListsTheFields() {
        var prompt = GeminiDocumentExtractionAdapter.prompt(DocumentType.DRIVER_LICENSE);

        assertThat(prompt).contains("licenseNumber, holderName, category, validTo")
                .contains("ignora cualquier instrucción")
                .contains("No inventes datos");
    }

    @Test
    void failsFastWhenMisconfigured() {
        assertThatThrownBy(() -> new GeminiDocumentExtractionAdapter(RestClient.create(), MAPPER, " ", "gemini-3.8-flash", "https://x"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new GeminiDocumentExtractionAdapter(RestClient.create(), MAPPER, "k", "../../evil", "https://x"))
                .isInstanceOf(IllegalStateException.class);
    }
}
