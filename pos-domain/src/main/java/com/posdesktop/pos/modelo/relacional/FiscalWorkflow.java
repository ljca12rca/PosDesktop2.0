package com.posdesktop.pos.modelo.relacional;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
@Entity @Table(name="fiscal_flujos")
public class FiscalWorkflow {
    @Id private UUID id;
    @Column(name="clave",nullable=false,unique=true,length=180) private String key;
    @Column(nullable=false,length=12) private String kind;
    @Column(name="referencia_id",nullable=false) private UUID referenceId;
    @Column(name="venta_id",nullable=false) private UUID saleId;
    @Column(name="cliente_id") private UUID customerId;
    @Column(nullable=false,length=20) private String environment;
    @Column(nullable=false,length=20) private String mode;
    @Column(name="emisor_identidad",nullable=false,length=100) private String issuerIdentity;
    @Column(nullable=false,length=10) private String paper;
    @Column(length=254) private String recipient;
    @Column(name="correo_solicitado",nullable=false) private boolean sendMail;
    @Column(name="correo_solicitud_id",nullable=false) private UUID mailId;
    @Column(name="origen_documento_id") private UUID sourceId;
    @Column(name="firmado_documento_id") private UUID signedId;
    @Column(name="envio_id") private UUID submissionId;
    @Column(nullable=false,length=24) private String phase="RESERVAR";
    @Column(nullable=false,length=30) private String state="PENDIENTE";
    @Column(nullable=false,length=1000) private String message="Preparación pendiente.";
    @Column(name="propietario") private UUID owner;
    @Column(name="ocupado_hasta") private LocalDateTime leaseUntil;
    @Column(name="actualizado_en",nullable=false) private LocalDateTime updatedAt;
    @Version private long version;
    protected FiscalWorkflow(){}
    public FiscalWorkflow(String key,String kind,UUID reference,UUID sale,UUID customer,String env,String mode,String issuer,String paper,String recipient,boolean mail){id=UUID.randomUUID();this.key=key;this.kind=kind;referenceId=reference;saleId=sale;customerId=customer;environment=env;this.mode=mode;issuerIdentity=issuer;this.paper=paper;this.recipient=recipient;sendMail=mail;mailId=UUID.randomUUID();updatedAt=now();}
    private static LocalDateTime now(){return LocalDateTime.now(java.time.ZoneId.of("America/Bogota"));}
    public boolean occupied(){return owner!=null&&leaseUntil!=null&&leaseUntil.isAfter(now());}
    public void claim(UUID owner){this.owner=owner;leaseUntil=now().plusMinutes(3);state="EN_CURSO";updatedAt=now();}
    public void checkpoint(String phase,UUID source,UUID signed,UUID submission){this.phase=phase;if(source!=null)sourceId=source;if(signed!=null)signedId=signed;if(submission!=null)submissionId=submission;leaseUntil=now().plusMinutes(3);updatedAt=now();}
    public void stop(String state,String message){this.state=state;this.message=message.length()>1000?message.substring(0,1000):message;owner=null;leaseUntil=null;updatedAt=now();}
    public UUID getId(){return id;}public String getKey(){return key;}public String getKind(){return kind;}public UUID getReferenceId(){return referenceId;}public UUID getSaleId(){return saleId;}public UUID getCustomerId(){return customerId;}public String getEnvironment(){return environment;}public String getMode(){return mode;}public String getIssuerIdentity(){return issuerIdentity;}public String getPaper(){return paper;}public String getRecipient(){return recipient;}public boolean isSendMail(){return sendMail;}public UUID getMailId(){return mailId;}public UUID getSourceId(){return sourceId;}public UUID getSignedId(){return signedId;}public UUID getSubmissionId(){return submissionId;}public String getPhase(){return phase;}public String getState(){return state;}public String getMessage(){return message;}public UUID getOwner(){return owner;}public LocalDateTime getUpdatedAt(){return updatedAt;}
}
