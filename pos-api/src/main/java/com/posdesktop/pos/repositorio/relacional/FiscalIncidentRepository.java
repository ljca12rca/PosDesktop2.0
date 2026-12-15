package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.FiscalIncident;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.*;
public interface FiscalIncidentRepository extends JpaRepository<FiscalIncident,UUID>{
    List<FiscalIncident> findTop100ByOrderByStartedAtDesc();
    Optional<FiscalIncident> findFirstByEnvironmentAndIssuerNitAndRestoredAtIsNull(String environment,String issuerNit);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select i from FiscalIncident i where i.id=:id") Optional<FiscalIncident> lock(UUID id);
}
