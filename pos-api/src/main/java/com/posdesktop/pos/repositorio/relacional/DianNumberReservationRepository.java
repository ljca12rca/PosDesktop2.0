package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.DianNumberReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface DianNumberReservationRepository extends JpaRepository<DianNumberReservation,String> {
    boolean existsByDocumentId(UUID documentId);
    java.util.Optional<DianNumberReservation> findByContextoAndNumero(String context,long number);
    @org.springframework.data.jpa.repository.Query("select (count(d)>0) from FiscalDocumentRecord d where d.id=:documentId and (exists(select o.ventaId from FiscalOperation o where o.documentoId=d.id and o.proveedor='DIAN_DIRECT') or exists(select a.id from FiscalAdjustmentRecord a where a.documentId=d.id and a.provider='DIAN_DIRECT' and a.environment='PRODUCCION' and a.state<>'DESCARTADO'))")
    boolean isCurrentProductionDocument(UUID documentId);
}
