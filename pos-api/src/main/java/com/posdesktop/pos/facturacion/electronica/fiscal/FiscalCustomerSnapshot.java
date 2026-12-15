package com.posdesktop.pos.facturacion.electronica.fiscal;
import com.posdesktop.pos.modelo.relacional.ClienteElectronico;
import com.posdesktop.pos.invoicing.domain.FiscalInvoice;
import com.posdesktop.pos.invoicing.domain.dian.DianCatalogs;
public record FiscalCustomerSnapshot(FiscalInvoice.Party party,String organization) {
    public static FiscalCustomerSnapshot from(ClienteElectronico customer){return from(customer,customer.getResponsabilidadesFiscales(),customer.getRegimenTributario());}
    public static FiscalCustomerSnapshot from(ClienteElectronico c,String duties,String scheme){
        if(duties==null||duties.isBlank()||scheme==null)throw new IllegalArgumentException("Completa responsabilidades y régimen tributario del cliente.");
        var catalogs=new DianCatalogs();String department=c.getDepartamentoCodigoDane(),city=c.getCiudadCodigoDane();if(city!=null&&city.matches("[0-9]{3}")&&department!=null)city=department+city;
        String type=switch(c.getTipoIdentificacion()){case "CC"->"13";case "NIT"->"31";case "CE"->"22";case "TI"->"12";case "PP"->"41";case "PEP"->"47";case "PPT"->"48";default->c.getTipoIdentificacion();};
        String organization=switch(c.getTipoPersona()){case "NATURAL"->"2";case "JURIDICA"->"1";default->throw new IllegalArgumentException("Naturaleza del cliente inválida.");};
        var party=new FiscalInvoice.Party(type,c.getIdentificacion(),c.getDigitoVerificacion(),DataicoSalePayload.customerName(c),duties,scheme,catalogs.require("party-tax",scheme),
                new FiscalInvoice.Address(c.getDireccion(),city,catalogs.require("municipality",city),department,catalogs.require("department",department),c.getPaisCodigo()));return new FiscalCustomerSnapshot(party,organization);
    }
}
