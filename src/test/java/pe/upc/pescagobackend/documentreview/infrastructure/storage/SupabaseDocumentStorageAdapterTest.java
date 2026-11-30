package pe.upc.pescagobackend.documentreview.infrastructure.storage;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStorageException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class SupabaseDocumentStorageAdapterTest {

    private static final String URL = "https://demo.supabase.co/";
    private static final String KEY = "carriers/7/soat/0b9c.pdf";
    private static final byte[] BYTES = "%PDF-1.7".getBytes();

    private MockRestServiceServer server;

    private SupabaseDocumentStorageAdapter adapter(String serviceKey) {
        var builder = SupabaseDocumentStorageAdapter.applyAuthHeaders(RestClient.builder(), serviceKey);
        server = MockRestServiceServer.bindTo(builder).build();
        return new SupabaseDocumentStorageAdapter(builder.build(), URL, serviceKey, "carrier-documents");
    }

    @Test
    void uploadsWithSecretKeyOnlyInApikeyHeader() {
        var adapter = adapter("sb_secret_abc");
        server.expect(requestTo("https://demo.supabase.co/storage/v1/object/carrier-documents/" + KEY))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("apikey", "sb_secret_abc"))
                .andExpect(headerDoesNotExist("Authorization"))
                .andExpect(header("x-upsert", "false"))
                .andExpect(header("Content-Type", "application/pdf"))
                .andExpect(content().bytes(BYTES))
                .andRespond(withSuccess("{\"Key\":\"x\"}", MediaType.APPLICATION_JSON));

        adapter.store(KEY, BYTES, "application/pdf");

        server.verify();
    }

    @Test
    void legacyJwtKeyIsAlsoSentAsBearer() {
        var adapter = adapter("eyJhbGciOiJIUzI1NiJ9.legacy");
        server.expect(requestTo("https://demo.supabase.co/storage/v1/object/carrier-documents/" + KEY))
                .andExpect(header("apikey", "eyJhbGciOiJIUzI1NiJ9.legacy"))
                .andExpect(header("Authorization", "Bearer eyJhbGciOiJIUzI1NiJ9.legacy"))
                .andRespond(withSuccess());

        adapter.store(KEY, BYTES, "application/pdf");

        server.verify();
    }

    @Test
    void downloadsFromAuthenticatedEndpoint() {
        var adapter = adapter("sb_secret_abc");
        server.expect(requestTo("https://demo.supabase.co/storage/v1/object/authenticated/carrier-documents/" + KEY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(BYTES, MediaType.APPLICATION_PDF));

        assertThat(adapter.load(KEY)).isEqualTo(BYTES);
    }

    @Test
    void providerErrorBecomesStorageExceptionWithoutLeakingTheKey() {
        var adapter = adapter("sb_secret_abc");
        server.expect(requestTo("https://demo.supabase.co/storage/v1/object/carrier-documents/" + KEY))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).body("{\"message\":\"new row violates row-level security\"}"));

        assertThatThrownBy(() -> adapter.store(KEY, BYTES, "application/pdf"))
                .isInstanceOf(DocumentStorageException.class)
                .hasMessageContaining("403")
                .hasMessageNotContaining("sb_secret_abc");
    }

    @Test
    void deleteNeverThrows() {
        var adapter = adapter("sb_secret_abc");
        server.expect(requestTo("https://demo.supabase.co/storage/v1/object/carrier-documents/" + KEY))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatCode(() -> adapter.delete(KEY)).doesNotThrowAnyException();
    }

    @Test
    void rejectsUnsafeStorageKeys() {
        var adapter = adapter("sb_secret_abc");

        assertThatThrownBy(() -> adapter.load("../secrets.txt")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.load("carriers/1/../../x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.load("carriers/1/a b.pdf")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failsFastWhenMisconfigured() {
        assertThatThrownBy(() -> new SupabaseDocumentStorageAdapter(RestClient.create(), "", "sb_secret_abc", "carrier-documents"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SupabaseDocumentStorageAdapter(RestClient.create(), URL, " ", "carrier-documents"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SupabaseDocumentStorageAdapter(RestClient.create(), URL, "sb_secret_abc", "Bad Bucket!"))
                .isInstanceOf(IllegalStateException.class);
    }
}
