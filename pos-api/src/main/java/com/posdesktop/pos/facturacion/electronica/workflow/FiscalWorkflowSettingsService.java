package com.posdesktop.pos.facturacion.electronica.workflow;
import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.facturacion.electronica.delivery.FiscalPdfRenderer;
import com.posdesktop.pos.repositorio.relacional.FiscalWorkflowSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class FiscalWorkflowSettingsService {
    private final FiscalWorkflowSettingsRepository settings;private final FiscalJson json;
    public FiscalWorkflowSettingsService(FiscalWorkflowSettingsRepository settings,FiscalJson json){this.settings=settings;this.json=json;}
    public record Configuration(boolean enabled,String environment,String paper,boolean automaticEmail){}
    public record Settings(Configuration configuration,long version){}
    public record Save(Configuration configuration,long version){}
    public static Configuration defaults(){return new Configuration(false,"PRUEBAS","MM80",false);}
    @Transactional(readOnly=true) public Settings get(){var row=settings.findById(1L).orElseThrow();return new Settings(row.getData()==null?defaults():json.read(row.getData(),Configuration.class),row.getVersion());}
    @Transactional public Settings save(Save r){if(r==null||r.configuration()==null)throw new IllegalArgumentException("Completa las opciones del flujo.");var c=r.configuration();FiscalSettingsService.environment(c.environment());try{FiscalPdfRenderer.Paper.valueOf(c.paper());}catch(Exception e){throw new IllegalArgumentException("Selecciona formato de papel.");}
        var row=settings.lock().orElseThrow();if(row.getVersion()!=r.version())throw new FiscalConflictException("El flujo cambió. Recarga antes de guardar.");row.setData(json.write(c));settings.saveAndFlush(row);return new Settings(c,row.getVersion());}
}
