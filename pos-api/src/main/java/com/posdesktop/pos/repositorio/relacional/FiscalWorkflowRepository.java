package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.FiscalWorkflow;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.*;
public interface FiscalWorkflowRepository extends JpaRepository<FiscalWorkflow,UUID>{
    Optional<FiscalWorkflow> findByKey(String key);
    List<FiscalWorkflow> findTop100ByOrderByUpdatedAtDesc();
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select f from FiscalWorkflow f where f.id=:id") Optional<FiscalWorkflow> lock(UUID id);
}
