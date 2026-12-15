package com.posdesktop.pos.modelo.relacional;
import jakarta.persistence.*;
@Entity @Table(name="fiscal_confianza_configuracion")
public class FiscalTrustSettings {
 @Id @Column(name="ambiente",length=20) private String environment;
 @Column(name="datos_json",columnDefinition="text") private String data;
 @Version private long version;
 protected FiscalTrustSettings(){}
 public String getEnvironment(){return environment;}public String getData(){return data;}public void setData(String value){data=value;}public long getVersion(){return version;}
}
