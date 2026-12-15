package com.posdesktop.pos.modelo.relacional;
import jakarta.persistence.*;
import java.util.UUID;
@Entity @Table(name="dian_reservas",uniqueConstraints=@UniqueConstraint(columnNames={"contexto","numero"}))
public class DianNumberReservation {
    @Id @Column(length=80) private String id;
    @Column(nullable=false,length=180) private String contexto;
    @Column(nullable=false) private long numero;
    @Column(name="documento_id",nullable=false) private UUID documentId;
    protected DianNumberReservation() { }
    public DianNumberReservation(String id,String context,long number,UUID document){this.id=id;contexto=context;numero=number;documentId=document;}
    public UUID documentId(){return documentId;}
    public String context(){return contexto;}
    public long number(){return numero;}
}
