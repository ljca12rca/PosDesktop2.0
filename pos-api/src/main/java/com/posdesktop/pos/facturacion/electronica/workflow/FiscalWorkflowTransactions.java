package com.posdesktop.pos.facturacion.electronica.workflow;

import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.modelo.relacional.*;
import com.posdesktop.pos.repositorio.relacional.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;

/** Leases and checkpoints commit before every external operation. Interrupted jobs resume the same identifiers. */
@Service
public class FiscalWorkflowTransactions {
    private final FiscalWorkflowRepository workflows;private final VentaRepositorio sales;private final FiscalEventRepository events;
    public FiscalWorkflowTransactions(FiscalWorkflowRepository workflows,VentaRepositorio sales,FiscalEventRepository events){this.workflows=workflows;this.sales=sales;this.events=events;}
    @Transactional(propagation=Propagation.REQUIRES_NEW) public FiscalWorkflow start(String kind,UUID ref,UUID sale,UUID customer,String env,String mode,String issuer,String paper,String recipient,boolean mail){
        sales.findForFiscalUpdate(sale).orElseThrow(()->new IllegalArgumentException("No existe la venta local."));String key=kind+"|"+env+"|"+ref;var previous=workflows.findByKey(key);if(previous.isPresent()){var old=previous.get();if(!Objects.equals(old.getCustomerId(),customer))throw new FiscalConflictException("El flujo ya está asociado a otro cliente.");return old;}
        return workflows.saveAndFlush(new FiscalWorkflow(key,kind,ref,sale,customer,env,mode,issuer,paper,recipient,mail));
    }
    public record Claim(FiscalWorkflow workflow,UUID owner){}
    @Transactional(propagation=Propagation.REQUIRES_NEW) public Claim claim(UUID id){var row=workflows.lock(id).orElseThrow();if(row.occupied()||Set.of("COMPLETO","SIMULACION_COMPLETA","RECHAZADO").contains(row.getState()))return new Claim(row,null);UUID owner=UUID.randomUUID();row.claim(owner);return new Claim(workflows.saveAndFlush(row),owner);}
    @Transactional(propagation=Propagation.REQUIRES_NEW) public FiscalWorkflow checkpoint(Claim c,String phase,UUID source,UUID signed,UUID submission){var row=owned(c);row.checkpoint(phase,source,signed,submission);return workflows.saveAndFlush(row);}
    @Transactional(propagation=Propagation.REQUIRES_NEW) public FiscalWorkflow stop(Claim c,String state,String message){var row=owned(c);row.stop(state,message);if(row.getSourceId()!=null)events.save(new FiscalEvent(row.getSourceId(),"FLUJO_"+state,message.length()>450?message.substring(0,450):message));return workflows.saveAndFlush(row);}
    @Transactional(readOnly=true) public FiscalWorkflow get(UUID id){return workflows.findById(id).orElseThrow(()->new IllegalArgumentException("No existe el seguimiento."));}
    @Transactional(readOnly=true) public List<FiscalWorkflow> history(){return workflows.findTop100ByOrderByUpdatedAtDesc();}
    private FiscalWorkflow owned(Claim claim){var row=workflows.lock(claim.workflow().getId()).orElseThrow();if(!Objects.equals(claim.owner(),row.getOwner()))throw new FiscalConflictException("Otro proceso retomó el seguimiento. Actualiza su estado.");return row;}
}
