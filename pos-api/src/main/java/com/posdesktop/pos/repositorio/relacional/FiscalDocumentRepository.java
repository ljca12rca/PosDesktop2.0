package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.FiscalDocumentRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface FiscalDocumentRepository extends JpaRepository<FiscalDocumentRecord,UUID> {
    Optional<FiscalDocumentRecord> findByHuella(String hash);
    List<FiscalDocumentRecord> findTop20ByFormatoAndNumeroContainingIgnoreCaseOrderByCreadoEnDesc(String format,String number);
    boolean existsByPropositoAndProveedorAndNumero(String purpose,String provider,String number);
    List<FiscalDocumentRecord> findTop200ByOrderByCreadoEnDesc();
    @org.springframework.data.jpa.repository.Query("select d from FiscalDocumentRecord d where d.formato in ('DIAN_INVOICE_V1','DIAN_TRANSCRIPTION_V1','DIAN_CONTINGENCY_V1') and (lower(d.numero) like lower(concat('%',:term,'%')) or lower(d.clienteNombre) like lower(concat('%',:term,'%'))) order by d.creadoEn desc")
    List<FiscalDocumentRecord> searchAdjustmentInvoices(String term,org.springframework.data.domain.Pageable page);
}
