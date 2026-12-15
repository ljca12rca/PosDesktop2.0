package com.posdesktop.pos.modelo.relacional;
import jakarta.persistence.*;
@Entity @Table(name="fiscal_flujo_configuracion")
public class FiscalWorkflowSettings {
    @Id private Long id=1L;
    @Column(name="datos_json",columnDefinition="text") private String data;
    @Version private long version;
    public FiscalWorkflowSettings(){}
    public String getData(){return data;}public void setData(String data){this.data=data;}public long getVersion(){return version;}
}
