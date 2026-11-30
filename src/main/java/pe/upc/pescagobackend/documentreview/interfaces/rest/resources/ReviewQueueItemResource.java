package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

import java.util.Date;

public record ReviewQueueItemResource(
        Long id,
        Long carrierId,
        String carrierName,
        Long vehicleId,
        String vehiclePlate,
        String documentType,
        String status,
        int documentVersion,
        long blockingObservations,
        long totalObservations,
        String extractionEngine,
        Date uploadedAt
) {
}
