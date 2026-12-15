package com.posdesktop.pos.facturacion.electronica.contingency;

import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.facturacion.electronica.integration.SaleFiscalSnapshotMapper;
import com.posdesktop.pos.invoicing.domain.*;
import com.posdesktop.pos.invoicing.domain.dian.DianSecrets;
import com.posdesktop.pos.invoicing.infrastructure.xml.DianContingencyGenerator;
import com.posdesktop.pos.modelo.relacional.*;
import com.posdesktop.pos.modelo.enumeraciones.MedioPagoVenta;
import com.posdesktop.pos.repositorio.relacional.*;
import com.posdesktop.pos.ventas.api.dto.RegistrarDetalleVentaRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

@Service
public class ContingencyDocumentService {
    public static final String PAPER_FORMAT="DIAN_TRANSCRIPTION_V1",DIAN_FORMAT="DIAN_CONTINGENCY_V1";
    private final FiscalIncidentRepository incidents;private final FiscalContingencyDocumentRepository records;private final DianSettingsRepository settings;
    private final FiscalDocumentRepository documents;private final FiscalOperationRepository operations;private final DianNumberReservationRepository reservations;private final DianNumberingSequenceRepository sequences;
    private final VentaRepositorio sales;private final ClienteElectronicoRepositorio customers;private final DianSubmissionRepository submissions;private final FiscalEventRepository events;
    private final FiscalJson json;private final FiscalSecretVault vault;private final SaleFiscalSnapshotMapper mapper;private final PaperSaleImporter importer;
    public ContingencyDocumentService(FiscalIncidentRepository incidents,FiscalContingencyDocumentRepository records,DianSettingsRepository settings,FiscalDocumentRepository documents,FiscalOperationRepository operations,DianNumberReservationRepository reservations,DianNumberingSequenceRepository sequences,VentaRepositorio sales,ClienteElectronicoRepositorio customers,DianSubmissionRepository submissions,FiscalEventRepository events,FiscalJson json,FiscalSecretVault vault,SaleFiscalSnapshotMapper mapper,PaperSaleImporter importer){this.incidents=incidents;this.records=records;this.settings=settings;this.documents=documents;this.operations=operations;this.reservations=reservations;this.sequences=sequences;this.sales=sales;this.customers=customers;this.submissions=submissions;this.events=events;this.json=json;this.vault=vault;this.mapper=mapper;this.importer=importer;}
    public record Paper(UUID requestId,UUID incidentId,UUID saleId,UUID customerId,LocalDateTime issuedAt,FiscalInvoice.Numbering authorization,long number,List<RegistrarDetalleVentaRequest> lines,MedioPagoVenta payment,BigDecimal received,String paperPdf) { @Override public String toString(){return "PaperTranscription[evidence=REDACTED]";} }
    public record Result(UUID id,UUID saleId,String number,String code,String state,LocalDateTime deadline,boolean overdue) { }
    private Result result(FiscalContingencyDocument d){var i=incidents.findById(d.getIncidentId()).orElseThrow();var attempts=submissions.findBySourceDocumentIdOrderByCreatedAtDesc(d.getDocumentId());String state=attempts.isEmpty()?(i.getRestoredAt()==null?"ESPERANDO_RESTABLECIMIENTO":"PENDIENTE_TRANSMISION"):attempts.getFirst().getMode()+" · "+attempts.getFirst().getState();return new Result(d.getDocumentId(),d.getSaleId(),d.getNumber(),d.getCode(),state,i.deadline(),i.deadline()!=null&&FiscalIncidentService.now().isAfter(i.deadline()));}
    @Transactional public Result paper(Paper r){
        if(r==null||r.requestId()==null||r.incidentId()==null||r.customerId()==null||r.issuedAt()==null||r.authorization()==null)throw new IllegalArgumentException("Completa la identificación del papel, su autorización, fecha y cliente.");
        var incident=incidents.findById(r.incidentId()).orElseThrow();var row=settings.lockSettings(incident.getEnvironment()).orElseThrow();incident=incidents.lock(incident.getId()).orElseThrow();
        if(!"FACTURADOR".equals(incident.getKind()))throw new IllegalArgumentException("La transcripción tipo 03 corresponde a contingencia del facturador.");
        validateDate(incident,r.issuedAt());String requestHash=json.hash(json.write(r));var previous=records.findByRequestId(r.requestId());if(previous.isPresent()){if(!requestHash.equals(previous.get().getRequestHash()))throw new FiscalConflictException("La solicitud ya existe con otros datos.");return result(previous.get());}
        var config=json.read(row.getDatosJson(),DianConfiguration.class);if(!config.issuer().identification().equals(incident.getIssuerNit()))throw new FiscalConflictException("El emisor no coincide con la declaración.");
        var auth=r.authorization();if(r.number()<auth.rangeFrom()||r.number()>auth.rangeUntil()||r.issuedAt().toLocalDate().isBefore(auth.validFrom())||r.issuedAt().toLocalDate().isAfter(auth.validUntil())||!auth.prefix().matches("[A-Za-z0-9]{0,20}"))throw new IllegalArgumentException("Revisa rango, prefijo, vigencia y número autorizado de talonario/papel.");
        String context=incident.getEnvironment()+"|"+incident.getIssuerNit()+"|"+auth.prefix()+"|"+auth.resolution();
        if(reservations.findByContextoAndNumero(context,r.number()).isPresent())throw new FiscalConflictException("Ese número de papel ya fue registrado. Consulta su transcripción.");
        var sequence=sequences.lock(context).orElseGet(()->new DianNumberingSequence(context,auth.rangeFrom()));sequence=sequences.saveAndFlush(sequence);
        byte[] proof=FiscalIncidentService.pdf(r.paperPdf());var customer=customers.findById(r.customerId()).orElseThrow(()->new IllegalArgumentException("Selecciona un cliente existente."));var buyer=FiscalCustomerSnapshot.from(customer);
        var secrets=vault.decrypt(row.getSecretosCifrados(),incident.getEnvironment());if(secrets.softwarePin()==null)throw new IllegalArgumentException("Configura el PIN del software para transcribir el papel.");
        var sale=r.saleId()==null?importer.create(r.requestId(),r.issuedAt(),r.lines(),r.payment(),r.received(),auth.prefix()+r.number()):sales.findForFiscalUpdate(r.saleId()).orElseThrow();
        if(operations.findById(sale.getId()).isPresent())throw new FiscalConflictException("Esta venta ya tiene una operación fiscal; no se transcribe dos veces.");
        if(!sale.getFechaVenta().toLocalDate().equals(r.issuedAt().toLocalDate()))throw new IllegalArgumentException("La venta vinculada debe tener la misma fecha del papel original.");
        Map<Integer,SaleFiscalSnapshotMapper.Classification> taxes=new HashMap<>();int index=0;
        for(var line:sale.getDetalles()){
            List<FiscalInvoice.Tax> classification;
            if(line.getTributosJson()!=null)classification=Arrays.asList(json.read(line.getTributosJson(),FiscalInvoice.Tax[].class));
            else{
                if(r.lines()==null||r.lines().size()!=sale.getDetalles().size())throw new IllegalArgumentException("Carga la venta y clasifica explícitamente los tributos de cada artículo original.");
                var input=r.lines().get(index);
                if(!Objects.equals(input.descripcion(),line.getDescripcion())||input.cantidad()==null||input.valorUnitario()==null||input.cantidad().compareTo(line.getCantidad())!=0||input.valorUnitario().compareTo(line.getPrecioUnitario())!=0)throw new FiscalConflictException("La transcripción no modifica artículos ni importes de la venta vinculada.");
                classification=SaleTaxes.validate(input.tributos());if(classification.isEmpty())throw new IllegalArgumentException("Selecciona el tratamiento tributario de cada artículo, incluso exento o excluido.");
            }
            taxes.put(line.getOrden(),new SaleFiscalSnapshotMapper.Classification("94",classification));index++;
        }
        String means=sale.getMedioPago()==MedioPagoVenta.TRANSFERENCIA_QR?"47":"10";
        var ordinary=mapper.snapshot(sale,new SaleFiscalSnapshotMapper.Context(auth.prefix()+r.number(),config.issuer(),buyer.party(),auth,new FiscalInvoice.Payment(means,r.issuedAt().toLocalDate(),"PAPEL-"+auth.prefix()+r.number()),taxes));
        var invoice=new FiscalInvoice(ordinary.sourceSaleId(),ordinary.number(),r.issuedAt().atOffset(ZoneOffset.ofHours(-5)),ordinary.currency(),ordinary.issuer(),ordinary.customer(),auth,ordinary.payment(),ordinary.lines(),ordinary.declaredPayable());
        var profile=config.profile(incident.getEnvironment(),buyer.organization(),"1");DianContingencyGenerator.Draft generated;char[] pin=secrets.softwarePin().toCharArray();try(var material=new DianSecrets("NO-CLAVE-TECNICA-EN-TIPO-03".toCharArray(),pin)){generated=new DianContingencyGenerator().paper(invoice,profile,material);}finally{Arrays.fill(pin,'\0');}
        String snapshot=json.write(new FiscalDraftService.Snapshot(1,invoice,profile,row.getVersion()));
        var doc=documents.saveAndFlush(new FiscalDocumentRecord(sale.getId(),customer.getId(),"BORRADOR","DIAN_DIRECT",incident.getEnvironment(),incident.getIssuerNit(),invoice.number(),PAPER_FORMAT,snapshot,generated.xml(),json.hash(snapshot+"\n"+generated.xml()),buyer.party().name(),invoice.declaredPayable()));
        var record=new FiscalContingencyDocument(doc.getId(),incident.getId(),sale.getId(),"03",invoice.number(),r.issuedAt(),null,proof,proof==null?null:FiscalIncidentService.hash(proof));record.request(r.requestId(),requestHash);records.saveAndFlush(record);
        reservations.saveAndFlush(new DianNumberReservation(incident.getEnvironment()+"|"+sale.getId(),context,r.number(),doc.getId()));if(sequence.next()<=r.number())sequence.advance(Math.addExact(r.number(),1));sequences.saveAndFlush(sequence);
        var operation=new FiscalOperation(sale.getId(),customer.getId(),"DIAN_DIRECT",doc.getId(),UUID.randomUUID());operation.changeState("RESERVADO");operations.saveAndFlush(operation);
        events.save(new FiscalEvent(doc.getId(),"PAPEL_TRANSCRITO","Tipo 03. Declaración "+incident.getId()+"; fecha original conservada; sin nueva venta si se vinculó una existente."));return result(record);
    }
    @Transactional public Result dian(UUID sourceId,UUID incidentId){
        var original=documents.findById(sourceId).orElseThrow();var row=settings.lockSettings(original.getAmbiente()).orElseThrow();var incident=incidents.lock(incidentId).orElseThrow();
        if(!"DIAN".equals(incident.getKind())||!original.getAmbiente().equals(incident.getEnvironment())||!original.getCuenta().equals(incident.getIssuerNit())||!"DIAN_INVOICE_V1".equals(original.getFormato()))throw new IllegalArgumentException("La declaración DIAN no corresponde a esta factura ordinaria.");
        var snapshot=json.read(original.getSnapshotJson(),FiscalDraftService.Snapshot.class);validateDate(incident,snapshot.invoice().issuedAt().toLocalDateTime());sales.findForFiscalUpdate(original.getVentaId()).orElseThrow();
        var previous=records.findByIncidentIdAndSaleId(incidentId,original.getVentaId());if(previous.isPresent())return result(previous.get());
        if(records.existsByOriginalDocumentId(sourceId))throw new FiscalConflictException("La factura ya tiene una copia de contingencia. Consulta el documento existente.");
        if(submissions.existsBySourceDocumentIdAndStateIn(sourceId,Set.of("EN_CURSO","RECIBIDO","PENDIENTE","ACEPTADO","INCIERTO")))throw new FiscalConflictException("Hay un intento previo sin descartar. Consulta su resultado; no se transforma un envío incierto automáticamente.");
        for(var old:submissions.findBySourceDocumentIdOrderByCreatedAtDesc(sourceId)){
            var locked=submissions.lock(old.getId()).orElseThrow();if("PREPARADO".equals(locked.getState())){locked.finish("CANCELADO",null,"Paquete sin enviar reemplazado por contingencia DIAN tipo 04.",null);submissions.saveAndFlush(locked);}
        }
        if(!json.hash(original.getSnapshotJson()+"\n"+original.getXml()).equals(original.getHuella()))throw new IllegalArgumentException("La evidencia original cambió.");
        var operation=operations.lockOperation(original.getVentaId()).orElse(null);
        if("PRODUCCION".equals(original.getAmbiente())&&(operation==null||!operation.getDocumentoId().equals(sourceId)||!"DIAN_DIRECT".equals(operation.getProveedor())))throw new FiscalConflictException("Selecciona la factura reservada vigente, no una previsualización.");
        var generated=new DianContingencyGenerator().dianOutage(original.getXml());
        var doc=documents.saveAndFlush(new FiscalDocumentRecord(original.getVentaId(),original.getClienteId(),"BORRADOR","DIAN_DIRECT",original.getAmbiente(),original.getCuenta(),original.getNumero(),DIAN_FORMAT,original.getSnapshotJson(),generated.xml(),json.hash(original.getSnapshotJson()+"\n"+generated.xml()),original.getClienteNombre(),original.getTotal()));
        var record=new FiscalContingencyDocument(doc.getId(),incidentId,original.getVentaId(),"04",original.getNumero(),snapshot.invoice().issuedAt().toLocalDateTime(),sourceId,null,null);records.saveAndFlush(record);
        if(operation!=null){operation.changeDocument(doc.getId());operations.saveAndFlush(operation);}events.save(new FiscalEvent(doc.getId(),"CONTINGENCIA_DIAN_PREPARADA","Tipo 04. Mismo número y CUFE que "+sourceId+". Aviso "+incidentId+". Pendiente de firma y validación posterior."));return result(record);
    }
    @Transactional(readOnly=true) public List<Result> documents(UUID incident){return records.findByIncidentIdOrderByOriginalDateAsc(incident).stream().map(this::result).toList();}
    @Transactional(readOnly=true) public boolean mustWait(UUID document){return records.findById(document).map(d->incidents.findById(d.getIncidentId()).orElseThrow().getRestoredAt()==null).orElse(false);}
    @Transactional(readOnly=true) public Optional<UUID> existing(UUID sale,String env){return records.findBySaleId(sale).stream().filter(r->documents.findById(r.getDocumentId()).map(d->env.equals(d.getAmbiente())).orElse(false)).map(FiscalContingencyDocument::getDocumentId).findFirst();}
    private static void validateDate(FiscalIncident i,LocalDateTime at){if(at.isBefore(i.getStartedAt())||at.isAfter(FiscalIncidentService.now())||(i.getRestoredAt()!=null&&at.isAfter(i.getRestoredAt())))throw new IllegalArgumentException("La fecha del documento debe estar dentro del periodo declarado de contingencia.");}
}
