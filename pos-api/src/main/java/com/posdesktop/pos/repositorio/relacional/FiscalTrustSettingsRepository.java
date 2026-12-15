package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.FiscalTrustSettings;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.Optional;
public interface FiscalTrustSettingsRepository extends JpaRepository<FiscalTrustSettings,String>{
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select s from FiscalTrustSettings s where s.environment=:env") Optional<FiscalTrustSettings> lock(String env);
}
