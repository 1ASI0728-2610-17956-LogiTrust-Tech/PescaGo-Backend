package pe.upc.pescagobackend.documentreview.domain.exceptions;

import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentAction;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;

/** Mapped to HTTP 409 by the REST layer (step 3). */
public class InvalidDocumentTransitionException extends RuntimeException {

    public InvalidDocumentTransitionException(DocumentAction action, DocumentStatus currentStatus) {
        super("Action " + action + " is not allowed when the document is " + currentStatus + ".");
    }
}
