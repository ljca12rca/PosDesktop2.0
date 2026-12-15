package com.posdesktop.pos.modelo.relacional;
import jakarta.persistence.*;
@Entity @Table(name="dian_numeracion")
public class DianNumberingSequence {
    @Id @Column(length=180) private String id;
    @Column(nullable=false) private long siguiente;
    @Version private long version;
    protected DianNumberingSequence() { }
    public DianNumberingSequence(String id,long next){this.id=id;this.siguiente=next;}
    public long next(){return siguiente;}
    public long version(){return version;}
    public void advance(long next){siguiente=next;}
    public long reserve(){long reserved=siguiente;siguiente=Math.addExact(siguiente,1);return reserved;}
}
