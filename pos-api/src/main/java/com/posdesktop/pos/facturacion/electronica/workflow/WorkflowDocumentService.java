package com.posdesktop.pos.facturacion.electronica.workflow;

import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.facturacion.electronica.contingency.*;
import com.posdesktop.pos.facturacion.electronica.dian.transport.DianTransportSettingsService;
import com.posdesktop.pos.modelo.relacional.*;
import com.posdesktop.pos.repositorio.relacional.*;
import org.springframework.stereotype.Service;
import java.util.*;

/** Resolves a document from persisted business facts; workflow orchestration does not rebuild historical invoices. */
@Service
public class WorkflowDocumentService {
    private final FiscalWorkflowSettingsService preferences;private final DianTransportSettingsService transport;private final DianSettingsRepository settings;private final FiscalJson json;
    private final FiscalWorkflowTransactions transactions;private final DianNumberingService numbers;private final FiscalAdjustmentRepository adjustments;private final ClienteElectronicoRepositorio customers;
    private final FiscalDocumentRepository documents;private final FiscalIncidentService incidents;private final ContingencyDocumentService contingencies;private final DianSubmissionRepository submissions;
    public WorkflowDocumentService(FiscalWorkflowSettingsService preferences,DianTransportSettingsService transport,DianSettingsRepository settings,FiscalJson json,FiscalWorkflowTransactions transactions,DianNumberingService numbers,FiscalAdjustmentRepository adjustments,ClienteElectronicoRepositorio customers,FiscalDocumentRepository documents,FiscalIncidentService incidents,ContingencyDocumentService contingencies,DianSubmissionRepository submissions){this.preferences=preferences;this.transport=transport;this.settings=settings;this.json=json;this.transactions=transactions;this.numbers=numbers;this.adjustments=adjustments;this.customers=customers;this.documents=documents;this.incidents=incidents;this.contingencies=contingencies;this.submissions=submissions;}
    public FiscalWorkflow startInvoice(UUID sale,UUID customer){if(customer==null)throw new IllegalArgumentException("Selecciona un cliente existente.");return start("VENTA",sale,sale,customer,preferences.get().configuration().environment());}
    public FiscalWorkflow startAdjustment(UUID id){var a=adjustments.findById(id).orElseThrow();if(!"DIAN_DIRECT".equals(a.getProvider())||"DESCARTADO".equals(a.getState()))throw new IllegalArgumentException("Selecciona un ajuste DIAN sin descartar.");var d=documents.findById(a.getDocumentId()).orElseThrow();return start("AJUSTE",id,a.getSaleId(),d.getClienteId(),a.getEnvironment());}
    public FiscalWorkflow startContingency(UUID id){var d=documents.findById(id).orElseThrow();if(!Set.of(ContingencyDocumentService.PAPER_FORMAT,ContingencyDocumentService.DIAN_FORMAT).contains(d.getFormato()))throw new IllegalArgumentException("Selecciona un documento de contingencia.");return start("CONTINGENCIA",id,d.getVentaId(),d.getClienteId(),d.getAmbiente());}
    private FiscalWorkflow start(String kind,UUID ref,UUID sale,UUID customer,String env){
        var c=config(env);String mode=transport.get().mode();if("PRODUCCION".equals(env)&&!"PRODUCCION".equals(mode))throw new IllegalArgumentException("Para ensayar usa PRUEBAS. El flujo de producción requiere su transporte y certificado verificado; no reserva numeración real para una simulación.");
        if("PRUEBAS".equals(env)&&"PRODUCCION".equals(mode))throw new IllegalArgumentException("El modo de transporte no corresponde al ambiente del documento.");
        var options=preferences.get().configuration();String recipient=customer==null?null:customers.findById(customer).map(ClienteElectronico::getEmail).orElse(null);boolean email=options.automaticEmail()&&recipient!=null&&!recipient.isBlank();
        if(email)recipient=com.posdesktop.pos.facturacion.electronica.delivery.FiscalDeliverySettingsService.address(recipient);
        return transactions.start(kind,ref,sale,customer,env,mode,c.issuer().identification()+"|"+c.softwareId(),options.paper(),recipient,email);
    }
    public UUID prepare(FiscalWorkflow flow){
        var c=config(flow.getEnvironment());if(!(c.issuer().identification()+"|"+c.softwareId()).equals(flow.getIssuerIdentity()))throw new FiscalConflictException("El emisor o software cambió. Restaura la configuración del seguimiento; no se redirige a otra empresa.");
        if("AJUSTE".equals(flow.getKind())){var a=adjustments.findById(flow.getReferenceId()).orElseThrow();if("DESCARTADO".equals(a.getState()))throw new IllegalArgumentException("El ajuste fue descartado.");return a.getDocumentId();}
        if("CONTINGENCIA".equals(flow.getKind()))return flow.getReferenceId();
        var recorded=contingencies.existing(flow.getSaleId(),flow.getEnvironment());if(recorded.isPresent())return recorded.get();
        var active=incidents.active(flow.getEnvironment(),c.issuer().identification());
        if(active.isPresent()&&"FACTURADOR".equals(active.get().getKind()))throw new FiscalConflictException("Contingencia del facturador abierta: expide la factura de papel y registra su transcripción vinculando esta venta. No vuelvas a cobrarla.");
        var row=settings.findById(flow.getEnvironment()).orElseThrow();var invoice=numbers.reserve(flow.getSaleId(),new DianNumberingService.Reserve(flow.getCustomerId(),flow.getEnvironment(),row.getVersion()));
        var doc=documents.findById(invoice.id()).orElseThrow();
        if(active.isPresent()&&"DIAN_INVOICE_V1".equals(doc.getFormato())&&submissions.findBySourceDocumentIdOrderByCreatedAtDesc(doc.getId()).isEmpty())return contingencies.dian(doc.getId(),active.get().getId()).id();
        return invoice.id();
    }
    private DianConfiguration config(String env){var row=settings.findById(env).orElseThrow();if(row.getDatosJson()==null)throw new IllegalArgumentException("Configura DIAN en "+env+" antes de procesar.");return json.read(row.getDatosJson(),DianConfiguration.class);}
}
