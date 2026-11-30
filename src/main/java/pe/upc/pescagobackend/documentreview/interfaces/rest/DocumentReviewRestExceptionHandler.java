package pe.upc.pescagobackend.documentreview.interfaces.rest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pe.upc.pescagobackend.documentreview.application.internal.outboundservices.storage.DocumentStorageException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.CarrierNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentTooLargeException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.DocumentVehicleNotFoundException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.InvalidDocumentTransitionException;
import pe.upc.pescagobackend.documentreview.domain.exceptions.UnsupportedDocumentContentException;

/** Error mapping for the documentreview REST controllers only (same ProblemDetail style as fleet v2). */
@RestControllerAdvice(basePackageClasses = DocumentReviewRestExceptionHandler.class)
public class DocumentReviewRestExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(DocumentReviewRestExceptionHandler.class);

    static final class CarrierProfileNotFoundException extends RuntimeException {
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied() {
        return problem(HttpStatus.FORBIDDEN, "Forbidden", "Access denied");
    }

    @ExceptionHandler({DocumentNotFoundException.class, DocumentVehicleNotFoundException.class, CarrierNotFoundException.class})
    public ResponseEntity<ProblemDetail> handleNotFound(RuntimeException exception) {
        return problem(HttpStatus.NOT_FOUND, "Not Found", exception.getMessage());
    }

    @ExceptionHandler(CarrierProfileNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleCarrierProfileNotFound() {
        return problem(HttpStatus.NOT_FOUND, "Not Found", "Carrier profile not found for this user.");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleBadRequest(IllegalArgumentException exception) {
        return problem(HttpStatus.BAD_REQUEST, "Bad Request", exception.getMessage());
    }

    @ExceptionHandler(InvalidDocumentTransitionException.class)
    public ResponseEntity<ProblemDetail> handleConflict(InvalidDocumentTransitionException exception) {
        return problem(HttpStatus.CONFLICT, "Conflict", exception.getMessage());
    }

    @ExceptionHandler(DocumentTooLargeException.class)
    public ResponseEntity<ProblemDetail> handleTooLarge(DocumentTooLargeException exception) {
        return problem(HttpStatus.PAYLOAD_TOO_LARGE, "Payload Too Large", exception.getMessage());
    }

    @ExceptionHandler(UnsupportedDocumentContentException.class)
    public ResponseEntity<ProblemDetail> handleUnsupported(UnsupportedDocumentContentException exception) {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported Media Type", exception.getMessage());
    }

    @ExceptionHandler(DocumentStorageException.class)
    public ResponseEntity<ProblemDetail> handleStorage(DocumentStorageException exception) {
        log.error("Document storage error: {}", exception.getMessage());
        return problem(HttpStatus.BAD_GATEWAY, "Bad Gateway", "Document storage is not available. Try again later.");
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String title, String detail) {
        var problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
        problemDetail.setTitle(title);
        return ResponseEntity.status(status).body(problemDetail);
    }
}
