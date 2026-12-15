package com.posdesktop.pos.facturacion.electronica.workflow;
import com.posdesktop.pos.auth.service.*;
import com.posdesktop.pos.auth.web.RequiresPermissions;
import com.posdesktop.pos.auth.exception.ForbiddenException;
import com.posdesktop.pos.shared.api.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequestMapping(ApiPaths.API_V1+"/facturacion/flujo")
public class FiscalWorkflowController {
 private final FiscalWorkflowService service;private final FiscalWorkflowSettingsService settings;
 public FiscalWorkflowController(FiscalWorkflowService service,FiscalWorkflowSettingsService settings){this.service=service;this.settings=settings;}
 public record Invoice(UUID customerId){}
 @GetMapping("/configuracion") @RequiresPermissions(PermisosSistema.VENTAS_VIEW)
 public ApiResponse<FiscalWorkflowSettingsService.Settings> settings(HttpServletRequest r){return ok(r,settings.get());}
 @PutMapping("/configuracion") public ApiResponse<FiscalWorkflowSettingsService.Settings> save(@RequestBody FiscalWorkflowSettingsService.Save b,HttpServletRequest r){var session=(AuthSessionData)r.getAttribute(AuthService.REQUEST_CONTEXT);if(session==null||!session.roles().contains("ADMIN"))throw new ForbiddenException("Solo ADMIN puede configurar el flujo.");return ok(r,settings.save(b));}
 @PostMapping("/ventas/{id}") @RequiresPermissions(PermisosSistema.VENTAS_EDIT)
 public ApiResponse<FiscalWorkflowService.Result> invoice(@PathVariable UUID id,@RequestBody Invoice b,HttpServletRequest r){return ok(r,service.invoice(id,b.customerId()));}
 @PostMapping("/ajustes/{id}") @RequiresPermissions(PermisosSistema.VENTAS_EDIT)
 public ApiResponse<FiscalWorkflowService.Result> adjustment(@PathVariable UUID id,HttpServletRequest r){return ok(r,service.adjustment(id));}
 @PostMapping("/contingencia/{id}") @RequiresPermissions(PermisosSistema.VENTAS_EDIT)
 public ApiResponse<FiscalWorkflowService.Result> contingency(@PathVariable UUID id,HttpServletRequest r){return ok(r,service.contingency(id));}
 @PostMapping("/{id}/continuar") @RequiresPermissions(PermisosSistema.VENTAS_EDIT)
 public ApiResponse<FiscalWorkflowService.Result> resume(@PathVariable UUID id,HttpServletRequest r){return ok(r,service.advance(id));}
 @GetMapping @RequiresPermissions(PermisosSistema.VENTAS_VIEW)
 public ApiResponse<List<FiscalWorkflowService.Result>> list(HttpServletRequest r){return ok(r,service.history());}
 @GetMapping("/{id}") @RequiresPermissions(PermisosSistema.VENTAS_VIEW)
 public ApiResponse<FiscalWorkflowService.Result> get(@PathVariable UUID id,HttpServletRequest r){return ok(r,service.get(id));}
 private static <T> ApiResponse<T> ok(HttpServletRequest r,T data){return ApiResponse.success("Seguimiento fiscal actualizado.",r.getRequestURI(),data);}
}
