package pe.upc.pescagobackend.documentreview.application.internal.outboundservices.extraction;

/** The engine could not read the document (unreadable image, provider error, timeout). */
public class DocumentExtractionException extends RuntimeException {

    private final String engine;
    private final String model;

    public DocumentExtractionException(String engine, String model, String message, Throwable cause) {
        super(message, cause);
        this.engine = engine;
        this.model = model;
    }

    public DocumentExtractionException(String engine, String model, String message) {
        this(engine, model, message, null);
    }

    public String getEngine() { return engine; }
    public String getModel() { return model; }
}
