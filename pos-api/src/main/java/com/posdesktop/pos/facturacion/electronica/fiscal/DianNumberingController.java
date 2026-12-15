package com.posdesktop.pos.facturacion.electronica.fiscal;
import com.posdesktop.pos.auth.service.PermisosSistema;
import com.posdesktop.pos.auth.web.RequiresPermissions;
import com.posdesktop.pos.shared.api.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequestMapping(ApiPaths.API_V1+"/facturacion")
public class DianNumberingController {
    private final DianNumberingService service;
    public DianNumberingController(DianNumberingService service){this.service=service;}
    @GetMapping("/dian/numeracion/{env}") @RequiresPermissions(PermisosSistema.VENTAS_VIEW)
    public ApiResponse<DianNumberingService.Status> get(@PathVariable String env,HttpServletRequest r){return ApiResponse.success("Numeración consultada.",r.getRequestURI(),service.get(env));}
    @PutMapping("/dian/numeracion/{env}")
    public ApiResponse<DianNumberingService.Status> save(@PathVariable String env,@RequestBody DianNumberingService.Save body,HttpServletRequest r){
        var session=(com.posdesktop.pos.auth.service.AuthSessionData)r.getAttribute(com.posdesktop.pos.auth.service.AuthService.REQUEST_CONTEXT);
        if(session==null||session.roles()==null||!session.roles().contains("ADMIN"))throw new com.posdesktop.pos.auth.exception.ForbiddenException("Solo ADMIN puede configurar la numeración.");
        return ApiResponse.success("Numeración guardada.",r.getRequestURI(),service.save(env,body));}
    @PostMapping("/ventas/{id}/reservar-dian") @RequiresPermissions(PermisosSistema.VENTAS_EDIT)
    public ApiResponse<FiscalDraftService.Result> reserve(@PathVariable UUID id,@Valid @RequestBody DianNumberingService.Reserve body,HttpServletRequest r){return ApiResponse.success("Número reservado. Documento sin enviar.",r.getRequestURI(),service.reserve(id,body));}
    @PostMapping("/ventas/{id}/corregir-dian") @RequiresPermissions(PermisosSistema.VENTAS_EDIT)
    public ApiResponse<FiscalDraftService.Result> correct(@PathVariable UUID id,@Valid @RequestBody DianNumberingService.Reserve body,HttpServletRequest r){return ApiResponse.success("Corrección preparada. Sin enviar.",r.getRequestURI(),service.correct(id,body));}
}
