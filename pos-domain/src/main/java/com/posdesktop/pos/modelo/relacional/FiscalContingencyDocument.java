package com.posdesktop.pos.modelo.relacional;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
@Entity @Table(name="fiscal_contingencia_documentos",uniqueConstraints=@UniqueConstraint(columnNames={"contingencia_id","venta_id"}))
public class FiscalContingencyDocument {
    @Id @Column(name="documento_id") private UUID documentId;
    @Column(name="contingencia_id",nullable=false) private UUID incidentId;
    @Column(name="venta_id",nullable=false) private UUID saleId;
    @Column(nullable=false,length=2) private String code;
    @Column(nullable=false,length=80) private String number;
    @Column(name="fecha_original",nullable=false) private LocalDateTime originalDate;
    @Column(name="origen_documento_id") private UUID originalDocumentId;
    @Column(name="papel_hash",length=64) private String paperHash;
    @Column(name="papel_pdf",columnDefinition="bytea") private byte[] paper;
    @Column(name="solicitud_id",unique=true) private UUID requestId;
    @Column(name="solicitud_hash",length=64) private String requestHash;
    public void request(UUID id,String hash){requestId=id;requestHash=hash;}
    public UUID getRequestId(){return requestId;}public String getRequestHash(){return requestHash;}
    protected FiscalContingencyDocument(){}
    public FiscalContingencyDocument(UUID doc,UUID incident,UUID sale,String code,String number,LocalDateTime date,UUID original,byte[] paper,String hash){documentId=doc;incidentId=incident;saleId=sale;this.code=code;this.number=number;originalDate=date;originalDocumentId=original;this.paper=paper==null?null:paper.clone();paperHash=hash;}
    public UUID getDocumentId(){return documentId;}public UUID getIncidentId(){return incidentId;}public UUID getSaleId(){return saleId;}public String getCode(){return code;}public String getNumber(){return number;}public LocalDateTime getOriginalDate(){return originalDate;}public UUID getOriginalDocumentId(){return originalDocumentId;}public byte[] getPaper(){return paper==null?null:paper.clone();}
}
