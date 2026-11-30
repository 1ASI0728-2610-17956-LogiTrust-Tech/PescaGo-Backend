package pe.upc.pescagobackend.documentreview.infrastructure.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStorageException;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStoragePort;

import java.net.URI;
import java.util.regex.Pattern;

/**
 * Supabase Storage (private bucket) through its REST API.
 *
 * <ul>
 *   <li>New keys ({@code sb_secret_...}) are not JWTs: they go only in the {@code apikey} header.</li>
 *   <li>Legacy {@code service_role} keys (JWT, start with {@code eyJ}) also go in {@code Authorization: Bearer}.</li>
 * </ul>
 * The key is never logged. Active only when {@code pescago.storage.provider=supabase}.
 */
@Component
@ConditionalOnProperty(name = "pescago.storage.provider", havingValue = "supabase")
public class SupabaseDocumentStorageAdapter implements DocumentStoragePort {

    private static final Logger log = LoggerFactory.getLogger(SupabaseDocumentStorageAdapter.class);
    private static final Pattern SAFE_KEY = Pattern.compile("[a-z0-9][a-z0-9/._-]{0,499}");
    private static final Pattern SAFE_BUCKET = Pattern.compile("[a-z0-9][a-z0-9._-]{1,62}");

    private final RestClient restClient;
    private final String baseUrl;
    private final String bucket;

    @Autowired
    public SupabaseDocumentStorageAdapter(
            RestClient.Builder restClientBuilder,
            @Value("${pescago.storage.supabase.url:}") String url,
            @Value("${pescago.storage.supabase.service-key:}") String serviceKey,
            @Value("${pescago.storage.supabase.bucket:carrier-documents}") String bucket,
            @Value("${pescago.storage.supabase.connect-timeout-ms:5000}") int connectTimeoutMs,
            @Value("${pescago.storage.supabase.read-timeout-ms:20000}") int readTimeoutMs
    ) {
        this(buildClient(restClientBuilder, serviceKey, connectTimeoutMs, readTimeoutMs), url, serviceKey, bucket);
    }

    /** Visible for tests (MockRestServiceServer-bound client). */
    SupabaseDocumentStorageAdapter(RestClient restClient, String url, String serviceKey, String bucket) {
        if (url == null || url.isBlank() || serviceKey == null || serviceKey.isBlank()) {
            throw new IllegalStateException(
                    "STORAGE_PROVIDER=supabase requires SUPABASE_URL and SUPABASE_SERVICE_KEY.");
        }
        if (bucket == null || !SAFE_BUCKET.matcher(bucket).matches()) {
            throw new IllegalStateException("SUPABASE_BUCKET is not a valid bucket name.");
        }
        this.restClient = restClient;
        this.baseUrl = url.trim().replaceAll("/+$", "");
        this.bucket = bucket;
        log.info("Document storage: Supabase bucket '{}'.", bucket);
    }

    static RestClient.Builder applyAuthHeaders(RestClient.Builder builder, String serviceKey) {
        var key = serviceKey == null ? "" : serviceKey.trim();
        return builder.defaultHeaders(headers -> {
            headers.set("apikey", key);
            if (key.startsWith("eyJ")) {
                headers.setBearerAuth(key);
            }
        });
    }

    private static RestClient buildClient(RestClient.Builder builder, String serviceKey, int connectMs, int readMs) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectMs);
        factory.setReadTimeout(readMs);
        return applyAuthHeaders(builder.requestFactory(factory), serviceKey).build();
    }

    @Override
    public void store(String storageKey, byte[] content, String contentType) {
        try {
            restClient.post()
                    .uri(objectUri("object/" + bucket + "/", storageKey))
                    .contentType(MediaType.parseMediaType(contentType))
                    .header("x-upsert", "false")
                    .body(content)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, response) -> {
                        throw new DocumentStorageException("Supabase upload failed (HTTP " + response.getStatusCode().value() + ").");
                    })
                    .toBodilessEntity();
        } catch (ResourceAccessException unreachable) {
            throw new DocumentStorageException("Supabase Storage is unreachable.", unreachable);
        }
    }

    @Override
    public byte[] load(String storageKey) {
        try {
            var body = restClient.get()
                    .uri(objectUri("object/authenticated/" + bucket + "/", storageKey))
                    .header(HttpHeaders.ACCEPT, MediaType.ALL_VALUE)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, response) -> {
                        throw new DocumentStorageException("Supabase download failed (HTTP " + response.getStatusCode().value() + ").");
                    })
                    .body(byte[].class);
            if (body == null) {
                throw new DocumentStorageException("Supabase returned an empty file.");
            }
            return body;
        } catch (ResourceAccessException unreachable) {
            throw new DocumentStorageException("Supabase Storage is unreachable.", unreachable);
        }
    }

    @Override
    public void delete(String storageKey) {
        try {
            restClient.delete()
                    .uri(objectUri("object/" + bucket + "/", storageKey))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException failure) {
            log.warn("Could not delete orphan file from Supabase Storage: {}", failure.getClass().getSimpleName());
        }
    }

    /** Keys are generated by the app; validating them keeps '/' unescaped and blocks path tricks. */
    private URI objectUri(String prefix, String storageKey) {
        if (storageKey == null || !SAFE_KEY.matcher(storageKey).matches() || storageKey.contains("..")) {
            throw new IllegalArgumentException("Invalid storage key.");
        }
        return URI.create(baseUrl + "/storage/v1/" + prefix + storageKey);
    }
}
