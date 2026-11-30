package pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction;

import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;

/**
 * Reads the fields of a document. Step 3 ships a deterministic fake; step 4 adds the vision LLM adapter.
 * Implementations throw {@link DocumentExtractionException} when the file cannot be read; the document
 * is then marked ILLEGIBLE. They never approve or reject anything.
 */
public interface DocumentExtractionPort {

    DocumentExtractionResult extract(DocumentType documentType, byte[] content, String contentType);
}
