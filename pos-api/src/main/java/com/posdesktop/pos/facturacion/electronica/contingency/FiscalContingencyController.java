package com.posdesktop.pos.facturacion.electronica.contingency;
import com.posdesktop.pos.auth.service.*;
import com.posdesktop.pos.auth.web.RequiresPermissions;
import com.posdesktop.pos.auth.exception.ForbiddenException;
import com.posdesktop.pos.shared.api.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequestMapping(ApiPaths.API_V1+"/facturacion/contingencia")
public class FiscalContingencyController {
 private final FiscalIncidentService incidents;private final ContingencyDocumentService documents;
 public FiscalContingencyController(FiscalIncidentService incidents,ContingencyDocumentService documents){this.incidents=incidents;this.documents=documents;}
 public record Convert(UUID sourceId,UUID incidentId){}
 @GetMapping @RequiresPermissions(PermisosSistema.VENTAS_VIEW)
 public ApiResponse<List<FiscalIncidentService.Summary>> history(HttpServletRequest r){return ok(r,incidents.history());}
 @PostMapping public ApiResponse<FiscalIncidentService.Summary> declare(@RequestBody FiscalIncidentService.Declare b,HttpServletRequest r){admin(r);return ok(r,incidents.declare(b));}
 @PostMapping("/{id}/restablecer") public ApiResponse<FiscalIncidentService.Summary> restore(@PathVariable UUID id,@RequestBody FiscalIncidentService.Restore b,HttpServletRequest r){admin(r);return ok(r,incidents.restore(id,b));}
 @GetMapping("/{id}/documentos") @RequiresPermissions(PermisosSistema.VENTAS_VIEW)
 public ApiResponse<List<ContingencyDocumentService.Result>> documents(@PathVariable UUID id,HttpServletRequest r){return ok(r,documents.documents(id));}
 @PostMapping("/papel") @RequiresPermissions(PermisosSistema.VENTAS_EDIT)
 public ApiResponse<ContingencyDocumentService.Result> paper(@RequestBody ContingencyDocumentService.Paper b,HttpServletRequest r){return ok(r,documents.paper(b));}
 @PostMapping("/dian") @RequiresPermissions(PermisosSistema.VENTAS_EDIT)
 public ApiResponse<ContingencyDocumentService.Result> dian(@RequestBody Convert b,HttpServletRequest r){return ok(r,documents.dian(b.sourceId(),b.incidentId()));}
 private static void admin(HttpServletRequest r){var s=(AuthSessionData)r.getAttribute(AuthService.REQUEST_CONTEXT);if(s==null||s.roles()==null||!s.roles().contains("ADMIN"))throw new ForbiddenException("Solo ADMIN puede declarar y cerrar contingencias.");}
 private static <T> ApiResponse<T> ok(HttpServletRequest r,T data){return ApiResponse.success("Contingencia actualizada.",r.getRequestURI(),data);}
}
