package com.posdesktop.pos.facturacion.electronica.fiscal;
import com.posdesktop.pos.facturacion.electronica.delivery.FiscalDocumentFiles;
import com.posdesktop.pos.repositorio.relacional.DianSubmissionRepository;
import org.springframework.stereotype.Service;
import java.util.UUID;
/** Shared proof of production acceptance; a simulated receipt never qualifies. */
@Service
public class DianAcceptanceService {
    private final DianSubmissionRepository submissions;private final FiscalDocumentFiles files;
    public DianAcceptanceService(DianSubmissionRepository submissions,FiscalDocumentFiles files){this.submissions=submissions;this.files=files;}
    public boolean accepted(UUID source){return submissions.findBySourceDocumentIdAndMode(source,"PRODUCCION").stream()
            .anyMatch(s->"ACEPTADO".equals(s.getState())&&files.official(s.getDocumentId()));}
}
