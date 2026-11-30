package pe.upc.pescagobackend.documentreview.infrastructure.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStorageException;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStoragePort;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps files in memory. For tests and local development only: everything is lost on restart.
 * Default when {@code pescago.storage.provider} is not set; production must use {@code supabase}.
 */
@Component
@ConditionalOnProperty(name = "pescago.storage.provider", havingValue = "memory", matchIfMissing = true)
public class InMemoryDocumentStorageAdapter implements DocumentStoragePort {

    private static final Logger log = LoggerFactory.getLogger(InMemoryDocumentStorageAdapter.class);

    private final Map<String, StoredObject> objects = new ConcurrentHashMap<>();

    private record StoredObject(byte[] content, String contentType) {
    }

    public InMemoryDocumentStorageAdapter() {
        log.warn("Document storage: IN MEMORY. Files are lost on restart. Set STORAGE_PROVIDER=supabase in production.");
    }

    @Override
    public void store(String storageKey, byte[] content, String contentType) {
        if (objects.putIfAbsent(storageKey, new StoredObject(content.clone(), contentType)) != null) {
            throw new DocumentStorageException("Storage key already exists.");
        }
    }

    @Override
    public byte[] load(String storageKey) {
        var object = objects.get(storageKey);
        if (object == null) {
            throw new DocumentStorageException("File not found in storage.");
        }
        return object.content().clone();
    }

    @Override
    public void delete(String storageKey) {
        objects.remove(storageKey);
    }

    public boolean contains(String storageKey) {
        return objects.containsKey(storageKey);
    }
}
