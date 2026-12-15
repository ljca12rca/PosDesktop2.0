package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.FiscalContingencyDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface FiscalContingencyDocumentRepository extends JpaRepository<FiscalContingencyDocument,UUID>{
    boolean existsByOriginalDocumentId(UUID id);
    Optional<FiscalContingencyDocument> findByOriginalDocumentId(UUID id);
    List<FiscalContingencyDocument> findBySaleId(UUID id);
    Optional<FiscalContingencyDocument> findByIncidentIdAndSaleId(UUID incident,UUID sale);
    List<FiscalContingencyDocument> findByIncidentIdOrderByOriginalDateAsc(UUID incident);
    Optional<FiscalContingencyDocument> findByRequestId(UUID requestId);
}
