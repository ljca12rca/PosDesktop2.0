package com.posdesktop.pos.repositorio.relacional;

import com.posdesktop.pos.modelo.relacional.Separado;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface SeparadoRepositorio extends JpaRepository<Separado, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select separado from Separado separado where separado.id = :id")
    Optional<Separado> findForUpdate(@Param("id") UUID id);

    Optional<Separado> findByNumeroSeparado(String numeroSeparado);

    long countByFechaSeparacion(LocalDate fechaSeparacion);

    List<Separado> findAllByOrderByFechaSeparacionDescNumeroSeparadoDesc();

    List<Separado> findByEstadoOrderByFechaSeparacionDescNumeroSeparadoDesc(
            com.posdesktop.pos.modelo.enumeraciones.EstadoSeparado estado
    );

    List<Separado> findByDescripcionArticuloContainingIgnoreCaseOrderByFechaSeparacionDescNumeroSeparadoDesc(
            String descripcionArticulo
    );

    List<Separado> findByEstadoAndDescripcionArticuloContainingIgnoreCaseOrderByFechaSeparacionDescNumeroSeparadoDesc(
            com.posdesktop.pos.modelo.enumeraciones.EstadoSeparado estado,
            String descripcionArticulo
    );
}
