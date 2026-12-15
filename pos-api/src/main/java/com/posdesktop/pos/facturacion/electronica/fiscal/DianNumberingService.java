package com.posdesktop.pos.facturacion.electronica.fiscal;

import com.posdesktop.pos.modelo.relacional.*;
import com.posdesktop.pos.repositorio.relacional.*;
import com.posdesktop.pos.invoicing.domain.FiscalInvoice;
import com.posdesktop.pos.invoicing.domain.SaleTaxes;
import java.time.*;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import static com.posdesktop.pos.invoicing.domain.dian.DianCatalogs.NO_FISCAL_RESPONSIBILITIES;
import static com.posdesktop.pos.invoicing.domain.dian.DianCatalogs.NO_PARTY_TAX_SCHEME;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Settings lock serializes initialization and allocation. Reservation and XML commit together, before any HTTP. */
@Service
public class DianNumberingService {
    private final DianSettingsRepository settings;
    private final DianNumberingSequenceRepository sequences;
    private final DianNumberReservationRepository reservations;
    private final FiscalDocumentRepository documents;
    private final FiscalDraftService drafts;
    private final FiscalJson json;
    private final VentaRepositorio sales;
    private final ClienteElectronicoRepositorio customers;
    private final FiscalOperationRepository operations;
    private final FacturaElectronicaRepositorio invoices;
    private final DianSubmissionRepository submissions;
    private final FiscalEventRepository events;
    public DianNumberingService(DianSettingsRepository settings,DianNumberingSequenceRepository sequences,
            DianNumberReservationRepository reservations,FiscalDocumentRepository documents,FiscalDraftService drafts,FiscalJson json,VentaRepositorio sales,ClienteElectronicoRepositorio customers,FiscalOperationRepository operations,FacturaElectronicaRepositorio invoices,DianSubmissionRepository submissions,FiscalEventRepository events){
        this.settings=settings;this.sequences=sequences;this.reservations=reservations;this.documents=documents;this.drafts=drafts;this.json=json;this.sales=sales;this.customers=customers;this.operations=operations;this.invoices=invoices;this.submissions=submissions;this.events=events;
    }
    public record Status(boolean configured,long next,long version,String prefix,String resolution,long from,long until,String context) { }
    public record Save(long next,long version,String context) { }
    public record Reserve(@jakarta.validation.constraints.NotNull UUID customerId,@jakarta.validation.constraints.NotBlank String environment,long configurationVersion) { }
    private DianConfiguration config(DianSettings row){if(row.getDatosJson()==null)throw new IllegalArgumentException("Guarda primero la configuración DIAN del ambiente.");return json.read(row.getDatosJson(),DianConfiguration.class);}
    private String key(String env,DianConfiguration c){return env+"|"+c.issuer().identification()+"|"+c.numbering().prefix()+"|"+c.numbering().resolution();}
    private Status status(String env,DianConfiguration c,DianNumberingSequence n){var r=c.numbering();return new Status(n!=null,n==null?r.rangeFrom():n.next(),n==null?-1:n.version(),r.prefix(),r.resolution(),r.rangeFrom(),r.rangeUntil(),key(env,c));}
    @Transactional(readOnly=true) public Status get(String env){env=FiscalSettingsService.environment(env);var c=config(settings.findById(env).orElseThrow());return status(env,c,sequences.findById(key(env,c)).orElse(null));}
    @Transactional public Status save(String env,Save request){env=FiscalSettingsService.environment(env);var c=config(settings.lockSettings(env).orElseThrow());var n=sequences.lock(key(env,c)).orElse(null);
        if(request==null||!key(env,c).equals(request.context())||request.version()!=(n==null?-1:n.version()))throw new FiscalConflictException("La numeración, el emisor o la resolución cambiaron. Recarga antes de guardar.");
        if(request.next()<c.numbering().rangeFrom()||request.next()>c.numbering().rangeUntil())throw new IllegalArgumentException("El siguiente número debe estar dentro del rango autorizado.");
        if(n!=null&&request.next()<n.next())throw new IllegalArgumentException("No puedes reutilizar números reservados.");
        if(n==null)n=new DianNumberingSequence(key(env,c),request.next());else n.advance(request.next());
        return status(env,c,sequences.saveAndFlush(n));
    }
    @Transactional public FiscalDraftService.Result reserve(UUID sale,Reserve r){
        String env=FiscalSettingsService.environment(r.environment());var row=settings.lockSettings(env).orElseThrow();var c=config(row);
        String id=env+"|"+sale;var previous=reservations.findById(id);
        if(previous.isPresent()){UUID active="PRODUCCION".equals(env)?operations.findById(sale).filter(o->"DIAN_DIRECT".equals(o.getProveedor())).map(FiscalOperation::getDocumentoId).orElse(previous.get().documentId()):previous.get().documentId();var d=documents.findById(active).orElseThrow();
            if(!d.getClienteId().equals(r.customerId()))throw new FiscalConflictException("Esta venta ya tiene un documento reservado para otro cliente.");
            return new FiscalDraftService.Result(d.getId(),d.getNumero(),"RESERVADO_SIN_FIRMA",d.getXml(),com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity.read(d.getXml()).key(),d.getHuella(),false);
        }
        if(row.getVersion()!=r.configurationVersion())throw new FiscalConflictException("La configuración cambió. Recarga.");
        var saleRecord=sales.findForFiscalUpdate(sale).orElseThrow(()->new IllegalArgumentException("No existe la venta."));
        if("PRODUCCION".equals(env)&&(operations.findById(sale).isPresent()||invoices.findByVentaId(sale).isPresent()))throw new FiscalConflictException("La venta ya tiene una operación fiscal. No puede emitirse de nuevo por otro proveedor.");
        var customer=customers.findById(r.customerId()).orElseThrow(()->new IllegalArgumentException("No existe el cliente."));
        var today=LocalDate.now(ZoneId.of("America/Bogota"));var range=c.numbering();
        if(today.isBefore(range.validFrom())||today.isAfter(range.validUntil()))throw new IllegalArgumentException("La resolución no está vigente.");
        var n=sequences.lock(key(env,c)).orElseThrow(()->new IllegalArgumentException("Un administrador debe configurar el siguiente consecutivo de emisión."));
        long number=n.next();if(number<range.rangeFrom()||number>range.rangeUntil())throw new IllegalArgumentException("Numeración agotada para esta resolución.");
        var result=prepareDocument(saleRecord,customer,env,r.configurationVersion(),number);
        reservations.saveAndFlush(new DianNumberReservation(id,key(env,c),number,result.id()));n.reserve();sequences.saveAndFlush(n);
        events.save(new FiscalEvent(result.id(),"NUMERO_RESERVADO",env+": "+result.number()+" reservado para la venta "+sale+". Sin envío; los reintentos conservan este documento."));
        if("PRODUCCION".equals(env)) {
            var operation=new FiscalOperation(sale,r.customerId(),"DIAN_DIRECT",result.id(),UUID.randomUUID());
            operation.changeState("RESERVADO");operations.saveAndFlush(operation);
        }
        return new FiscalDraftService.Result(result.id(),result.number(),"RESERVADO_SIN_FIRMA",result.xml(),result.cufe(),result.hash(),false);
    }
    /** Explicit correction only after a definitive production rejection. The original reservation and evidence remain. */
    @Transactional public FiscalDraftService.Result correct(UUID sale,Reserve r){
        if(!"PRODUCCION".equals(r.environment()))throw new IllegalArgumentException("Esta acción corrige una emisión de producción rechazada.");
        var row=settings.lockSettings("PRODUCCION").orElseThrow();var c=config(row);sales.findForFiscalUpdate(sale).orElseThrow();
        if(row.getVersion()!=r.configurationVersion())throw new FiscalConflictException("La configuración cambió. Recarga.");
        var operation=operations.lockOperation(sale).orElseThrow(()->new IllegalArgumentException("La venta no tiene emisión reservada."));
        if(!"DIAN_DIRECT".equals(operation.getProveedor())||!operation.getClienteId().equals(r.customerId()))throw new FiscalConflictException("La operación pertenece a otro proveedor o cliente.");
        var prior=submissions.findBySourceDocumentIdAndMode(operation.getDocumentoId(),"PRODUCCION");
        if(prior.stream().noneMatch(s->"RECHAZADO".equals(s.getState()))||prior.stream().anyMatch(s->!java.util.Set.of("RECHAZADO","CANCELADO").contains(s.getState())))
            throw new FiscalConflictException("Solo puedes corregir tras un rechazo DIAN definitivo, sin paquetes pendientes, inciertos o aceptados. Consulta primero el resultado.");
        var reservation=reservations.findById("PRODUCCION|"+sale).orElseThrow();
        if(!reservation.context().equals(key("PRODUCCION",c)))throw new FiscalConflictException("Conserva emisor, prefijo y resolución de la reserva original.");
        var saleRecord=sales.findForFiscalUpdate(sale).orElseThrow();var customer=customers.findById(r.customerId()).orElseThrow();
        var result=prepareDocument(saleRecord,customer,"PRODUCCION",r.configurationVersion(),reservation.number());
        if(result.id().equals(operation.getDocumentoId()))throw new IllegalArgumentException("No hay cambios en el documento. Corrige primero los datos que causaron el rechazo.");
        UUID previous=operation.getDocumentoId();operation.changeDocument(result.id());operation.changeState("RESERVADO");operations.saveAndFlush(operation);
        events.save(new FiscalEvent(result.id(),"CORRECCION_TRAS_RECHAZO","Reemplaza la preparación "+previous+". Conserva número, reserva y evidencia anteriores. Sin enviar."));
        return new FiscalDraftService.Result(result.id(),result.number(),"RESERVADO_SIN_FIRMA",result.xml(),result.cufe(),result.hash(),false);
    }
    private FiscalDraftService.Result prepareDocument(Venta sale,ClienteElectronico customer,String environment,long version,long number){
        String responsibilities = customer.getResponsabilidadesFiscales();
        String taxScheme = customer.getRegimenTributario();
        var lines = sale.getDetalles().stream().map(detail -> {
            var taxes = detail.getTributosJson() == null ? List.<FiscalInvoice.Tax>of()
                    : Arrays.asList(json.read(detail.getTributosJson(), FiscalInvoice.Tax[].class));
            if (taxes.isEmpty() && detail.getImpuesto().signum() != 0) {
                throw new IllegalArgumentException("El artículo " + detail.getOrden()
                        + " tiene impuestos cobrados sin clasificación tributaria guardada.");
            }
            return new FiscalDraftService.LineClassification(detail.getOrden(), "94",
                    taxes.isEmpty() ? SaleTaxes.WITHOUT_TAXES : taxes);
        }).toList();
        String payment=sale.getMedioPago()==com.posdesktop.pos.modelo.enumeraciones.MedioPagoVenta.TRANSFERENCIA_QR?"47":"10";
        return drafts.generate(sale.getId(),new FiscalDraftService.Request(customer.getId(),environment,version,number,
                responsibilities == null || responsibilities.isBlank() ? NO_FISCAL_RESPONSIBILITIES : responsibilities,
                taxScheme == null || taxScheme.isBlank() ? NO_PARTY_TAX_SCHEME : taxScheme,
                "1",payment,sale.getFechaVenta().toLocalDate(),lines,List.of(),List.of()));
    }

}
