package com.posdesktop.pos.modelo.relacional;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
@Entity @Table(name="fiscal_contingencias")
public class FiscalIncident {
    @Id private UUID id;
    @Column(nullable=false,length=20) private String environment;
    @Column(nullable=false,length=20) private String kind;
    @Column(name="emisor_nit",nullable=false,length=15) private String issuerNit;
    @Column(name="inicio",nullable=false) private LocalDateTime startedAt;
    @Column(name="restablecido") private LocalDateTime restoredAt;
    @Column(nullable=false,length=1000) private String reference;
    @Column(name="declaracion_pdf",columnDefinition="bytea") private byte[] evidence;
    @Column(name="evidencia_hash",length=64) private String evidenceHash;
    @Version private long version;
    protected FiscalIncident(){}
    public FiscalIncident(UUID id,String env,String kind,String nit,LocalDateTime start,String reference,byte[] proof,String hash){this.id=id;environment=env;this.kind=kind;issuerNit=nit;startedAt=start;this.reference=reference;evidence=proof==null?null:proof.clone();evidenceHash=hash;}
    public void restore(LocalDateTime at){restoredAt=at;}
    public UUID getId(){return id;}public String getEnvironment(){return environment;}public String getKind(){return kind;}public String getIssuerNit(){return issuerNit;}public LocalDateTime getStartedAt(){return startedAt;}public LocalDateTime getRestoredAt(){return restoredAt;}public String getReference(){return reference;}public byte[] getEvidence(){return evidence==null?null:evidence.clone();}public String getEvidenceHash(){return evidenceHash;}public long getVersion(){return version;}
    public LocalDateTime deadline(){return restoredAt==null?null:restoredAt.plusHours(48);}
}
