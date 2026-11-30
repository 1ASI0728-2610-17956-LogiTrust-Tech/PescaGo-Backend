package pe.upc.pescagobackend.documentreview.infrastructure.persistence.jpa.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pe.upc.pescagobackend.documentreview.domain.model.aggregates.CarrierDocument;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentStatus;
import pe.upc.pescagobackend.documentreview.domain.model.enums.DocumentType;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface CarrierDocumentRepository extends JpaRepository<CarrierDocument, Long> {

    List<CarrierDocument> findByCarrierIdOrderByCreatedAtDesc(Long carrierId);

    Page<CarrierDocument> findByStatus(DocumentStatus status, Pageable pageable);

    long countByStatus(DocumentStatus status);

    /** Open older versions of the same slot, to supersede them when a newer version is uploaded. */
    List<CarrierDocument> findByCarrierIdAndDocumentTypeAndVehicleIdAndStatusIn(
            Long carrierId, DocumentType documentType, Long vehicleId, Collection<DocumentStatus> statuses);

    List<CarrierDocument> findByCarrierIdAndDocumentTypeAndVehicleIdIsNullAndStatusIn(
            Long carrierId, DocumentType documentType, Collection<DocumentStatus> statuses);

    List<CarrierDocument> findByCarrierIdIn(Collection<Long> carrierIds);

    /** Latest version for vehicle-bound types (SOAT, tarjeta de propiedad, habilitación sanitaria). */
    Optional<CarrierDocument> findTopByCarrierIdAndDocumentTypeAndVehicleIdOrderByDocumentVersionDesc(
            Long carrierId, DocumentType documentType, Long vehicleId);

    /** Latest version for types without vehicle (licencia de conducir). */
    Optional<CarrierDocument> findTopByCarrierIdAndDocumentTypeAndVehicleIdIsNullOrderByDocumentVersionDesc(
            Long carrierId, DocumentType documentType);
}
