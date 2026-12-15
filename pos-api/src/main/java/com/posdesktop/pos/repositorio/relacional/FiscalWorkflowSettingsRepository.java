package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.FiscalWorkflowSettings;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.Optional;
public interface FiscalWorkflowSettingsRepository extends JpaRepository<FiscalWorkflowSettings,Long>{
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select f from FiscalWorkflowSettings f where f.id=1") Optional<FiscalWorkflowSettings> lock();
}
