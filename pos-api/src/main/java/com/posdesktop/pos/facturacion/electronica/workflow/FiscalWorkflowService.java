package com.posdesktop.pos.facturacion.electronica.workflow;

import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.facturacion.electronica.contingency.ContingencyDocumentService;
import com.posdesktop.pos.facturacion.electronica.delivery.*;
import com.posdesktop.pos.facturacion.electronica.dian.transport.*;
import com.posdesktop.pos.modelo.relacional.*;
import com.posdesktop.pos.repositorio.relacional.DianSubmissionRepository;
import com.posdesktop.pos.repositorio.relacional.FiscalMailRepository;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.*;

/** Durable saga: no database lock spans network IO; uncertain transmissions are consulted, never reposted. */
@Service
public class FiscalWorkflowService {
    private final FiscalWorkflowTransactions transactions;private final WorkflowDocumentService preparer;private final FiscalSignatureService signatures;
    private final DianTransportTransactions transport;private final DianTransportService dispatch;private final DianTransportSettingsService mode;private final DianSubmissionRepository submissions;
    private final FiscalMailService mail;private final FiscalMailRepository mailAttempts;private final FiscalDocumentFiles files;private final ContingencyDocumentService contingencies;
    public FiscalWorkflowService(FiscalWorkflowTransactions transactions,WorkflowDocumentService preparer,FiscalSignatureService signatures,DianTransportTransactions transport,DianTransportService dispatch,DianTransportSettingsService mode,DianSubmissionRepository submissions,FiscalMailService mail,FiscalMailRepository mailAttempts,FiscalDocumentFiles files,ContingencyDocumentService contingencies){this.transactions=transactions;this.preparer=preparer;this.signatures=signatures;this.transport=transport;this.dispatch=dispatch;this.mode=mode;this.submissions=submissions;this.mail=mail;this.mailAttempts=mailAttempts;this.files=files;this.contingencies=contingencies;}
    public record Result(UUID id,UUID saleId,String kind,String environment,String state,String phase,String message,UUID documentId,UUID submissionId,String paper,boolean canPrint,boolean continueAutomatically,LocalDateTime updatedAt,String number,String customer,java.math.BigDecimal total,boolean creditNote,String mailStatus,String recipient){}
    public Result invoice(UUID sale,UUID customer){return advance(preparer.startInvoice(sale,customer).getId());}
    public Result adjustment(UUID id){return advance(preparer.startAdjustment(id).getId());}
    public Result contingency(UUID id){return advance(preparer.startContingency(id).getId());}
    public Result get(UUID id){return result(transactions.get(id));}
    public List<Result> history(){return transactions.history().stream().map(this::result).toList();}
    public Result advance(UUID id){var claim=transactions.claim(id);var job=claim.workflow();if(claim.owner()==null)return result(job);
        try{for(int step=0;step<12;step++){
            switch(job.getPhase()){
                case "RESERVAR"->{UUID source=preparer.prepare(job);job=transactions.checkpoint(claim,"FIRMAR",source,null,null);}
                case "FIRMAR"->{
                    var existing=submissions.findBySourceDocumentIdAndMode(job.getSourceId(),job.getMode()).stream().filter(s->!Set.of("CANCELADO","RECHAZADO").contains(s.getState())).findFirst();
                    if(existing.isPresent()){var packet=existing.get();job=transactions.checkpoint(claim,"CONSULTAR",null,packet.getDocumentId(),packet.getId());}
                    else{var signed=signatures.sign(job.getSourceId());job=transactions.checkpoint(claim,"PREPARAR",null,signed.id(),null);}
                }
                case "PREPARAR"->{
                    if(!mode.get().mode().equals(job.getMode()))throw new FiscalConflictException("El modo de transporte cambió. Restaura el modo original del seguimiento antes de preparar.");
                    var packet=transport.prepare(job.getSignedId());job=transactions.checkpoint(claim,"ENVIAR",null,null,packet.getId());
                }
                case "ENVIAR"->{
                    if(contingencies.mustWait(job.getSourceId())){
                        if(files.contingencyDeliverable(job.getSignedId())&&job.isSendMail())mail.send(job.getSignedId(),new FiscalMailService.Request(job.getMailId(),job.getRecipient(),FiscalPdfRenderer.Paper.valueOf(job.getPaper())));
                        return result(transactions.stop(claim,"ESPERA_RESTABLECIMIENTO","Contingencia registrada. Entrega y validación son estados distintos; transmite al restablecerse el servicio."));
                    }
                    var packet=transport.get(job.getSubmissionId());job=transactions.checkpoint(claim,"CONSULTAR",null,null,null);
                    if("PREPARADO".equals(packet.getState()))dispatch.execute(packet.getId(),false);
                }
                case "CONSULTAR"->{
                    var packet=transport.get(job.getSubmissionId());
                    if("PREPARADO".equals(packet.getState())){job=transactions.checkpoint(claim,"ENVIAR",null,null,null);continue;}
                    if("RECHAZADO".equals(packet.getState()))return result(transactions.stop(claim,"RECHAZADO","DIAN rechazó el documento. Revisa la evidencia antes de corregirlo."));
                    if("CANCELADO".equals(packet.getState()))return result(transactions.stop(claim,"BLOQUEADO","El paquete fue descartado. Revisa su evidencia."));
                    if("ACEPTADO".equals(packet.getState())){job=transactions.checkpoint(claim,"ENTREGAR",null,null,null);continue;}
                    if("EN_CURSO".equals(packet.getState())&&packet.getUpdatedAt().isAfter(com.posdesktop.pos.facturacion.electronica.contingency.FiscalIncidentService.now().minusMinutes(3)))return result(transactions.stop(claim,"PENDIENTE","Envío en curso. Se consultará el mismo intento, sin volver a enviarlo."));
                    packet=dispatch.execute(packet.getId(),true);
                    if(!Set.of("ACEPTADO","RECHAZADO").contains(packet.getState())&&!"SIMULACION".equals(packet.getMode()))return result(transactions.stop(claim,"PENDIENTE","Documento enviado. Validación pendiente de confirmar."));
                }
                case "ENTREGAR"->{
                    if ("HABILITACION".equals(job.getMode())) {
                        return result(transactions.stop(claim, "COMPLETO",
                                "Factura validada por DIAN en habilitación."));
                    }
                    boolean simulated="SIMULACION".equals(job.getMode());if(!simulated&&!files.official(job.getSignedId()))return result(transactions.stop(claim,"PENDIENTE","La aceptación requiere una respuesta DIAN firmada, confiable y correlacionada."));
                    String suffix="";if(job.isSendMail()){
                        var sent=mail.send(job.getSignedId(),new FiscalMailService.Request(UUID.nameUUIDFromBytes((job.getMailId()+"|VALIDADA").getBytes(java.nio.charset.StandardCharsets.UTF_8)),job.getRecipient(),FiscalPdfRenderer.Paper.valueOf(job.getPaper())));
                        if(!Set.of("ENVIADO","SIMULADO").contains(sent.getState()))return result(transactions.stop(claim,"REVISAR_CORREO","Documento validado. Revisa el correo: "+sent.getMessage()));
                        suffix="SIMULADO".equals(sent.getState())?" Correo simulado.":" Correo aceptado por SMTP; no confirma lectura.";
                    }
                    return result(transactions.stop(claim,simulated?"SIMULACION_COMPLETA":"COMPLETO",(simulated?"Prueba local completada. Sin aceptación DIAN.":"Factura validada por DIAN; lista para entregar.")+suffix));
                }
                default->throw new IllegalArgumentException("Fase de seguimiento desconocida.");
            }
        }return result(transactions.stop(claim,"PENDIENTE","Seguimiento guardado. Continúa desde el mismo documento."));
        }catch(RuntimeException error){String message=error.getMessage()==null?"No se pudo completar. Revisa el seguimiento guardado.":error.getMessage();return result(transactions.stop(claim,"BLOQUEADO",message));}
    }
    private Result result(FiscalWorkflow job){boolean printable=false;if(job.getSignedId()!=null){
        if("PRUEBAS".equals(job.getEnvironment()))printable=Set.of("SIMULACION_COMPLETA","COMPLETO","REVISAR_CORREO","ESPERA_RESTABLECIMIENTO").contains(job.getState());
        else printable=files.official(job.getSignedId())||files.contingencyDeliverable(job.getSignedId());
    }
        var doc=job.getSourceId()==null?null:files.document(job.getSourceId());
        boolean credit=doc!=null&&"DIAN_CREDIT_NOTE_V1".equals(doc.getFormato());
        UUID targetDocId=job.getSignedId()==null?job.getSourceId():job.getSignedId();
        var latestMail=targetDocId==null?Optional.<FiscalMailAttempt>empty():mailAttempts.findByDocumentIdOrderByCreatedAtDesc(targetDocId).stream().findFirst();
        String mailStatus=latestMail.map(FiscalMailAttempt::getState).orElse(job.isSendMail()?"PENDIENTE":(job.getRecipient()!=null&&!job.getRecipient().isBlank()?"NO_SOLICITADO":"SIN_CORREO"));
        String recipient=latestMail.map(FiscalMailAttempt::getRecipient).orElse(job.getRecipient());
        return new Result(job.getId(),job.getSaleId(),job.getKind(),job.getEnvironment(),job.getState(),job.getPhase(),job.getMessage(),targetDocId,job.getSubmissionId(),job.getPaper(),printable,"PENDIENTE".equals(job.getState())||"EN_CURSO".equals(job.getState()),job.getUpdatedAt(),doc==null?"Pendiente":doc.getNumero(),doc==null?"":doc.getClienteNombre(),doc==null?java.math.BigDecimal.ZERO:doc.getTotal(),credit,mailStatus,recipient);}
}
