package pe.upc.pescagobackend.documentreview.domain.model.commands;

import java.util.Map;

public record CorrectDocumentFieldsCommand(
        Long documentId,
        Long carrierId,
        Long actorUserId,
        Map<String, String> corrections
) {
}
