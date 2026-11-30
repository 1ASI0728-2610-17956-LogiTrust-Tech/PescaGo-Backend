package pe.upc.pescagobackend.documentreview.application.internal.status;

import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;

/** Keeps only the highest version of each (document type, vehicle) slot. Older versions are history. */
public final class LatestDocumentVersions {

    private record Slot(DocumentType type, Long vehicleId) {
    }

    private LatestDocumentVersions() {
    }

    public static List<CarrierDocument> of(Collection<CarrierDocument> documents) {
        var latest = new LinkedHashMap<Slot, CarrierDocument>();
        for (var document : documents) {
            latest.merge(new Slot(document.getDocumentType(), document.getVehicleId()), document,
                    (current, candidate) -> candidate.getDocumentVersion() > current.getDocumentVersion() ? candidate : current);
        }
        return List.copyOf(latest.values());
    }
}
