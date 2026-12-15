package com.posdesktop.pos.repositorio.relacional;
import com.posdesktop.pos.modelo.relacional.DianNumberingSequence;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.Optional;
public interface DianNumberingSequenceRepository extends JpaRepository<DianNumberingSequence,String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select n from DianNumberingSequence n where n.id=:id")
    Optional<DianNumberingSequence> lock(String id);
}
