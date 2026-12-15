package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.FiscalTrustCheck;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface FiscalTrustCheckRepository extends JpaRepository<FiscalTrustCheck,UUID>{}
