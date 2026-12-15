package com.posdesktop.pos.invoicing.infrastructure.xml;

import com.posdesktop.pos.invoicing.domain.*;
import com.posdesktop.pos.invoicing.domain.dian.*;
import com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity;
import java.io.StringWriter;
import javax.xml.XMLConstants;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

/** Anexo 1.9, 11.4.1 and 12: paper transcription uses PIN/CUDE; DIAN outage preserves CUFE. */
public final class DianContingencyGenerator {
    public record Draft(String xml,String key,String typeCode) { }
    public Draft paper(FiscalInvoice paper,DianProfile profile,DianSecrets secrets){
        var original=new DianInvoiceDraftGenerator().generate(paper,profile,secrets);
        String cude=DianIdentifiers.cude(paper,new InvoiceCalculator().calculate(paper),profile,secrets);
        return decorate(original.xml(),"03",cude,profile.environment().qr(cude));
    }
    public Draft dianOutage(String unsigned){
        var identity=DianDocumentIdentity.read(unsigned);
        if(!"01".equals(DianDocumentIdentity.typeCode(unsigned)))throw new IllegalArgumentException("Selecciona una factura ordinaria sin firma.");
        return decorate(unsigned,"04",identity.key(),null);
    }
    private Draft decorate(String xml,String type,String key,String qr){try{
        var doc=DianInvoiceDraftGenerator.parse(xml);var root=doc.getDocumentElement();
        if(doc.getElementsByTagNameNS(javax.xml.crypto.dsig.XMLSignature.XMLNS,"Signature").getLength()!=0)throw new IllegalArgumentException("Transforma el original sin firma y firma una nueva copia; no alteres evidencia firmada.");
        DianDocumentIdentity.child(root,DianInvoiceDraftGenerator.CBC,"InvoiceTypeCode").setTextContent(type);
        var uuid=DianDocumentIdentity.child(root,DianInvoiceDraftGenerator.CBC,"UUID");uuid.setTextContent(key);uuid.setAttribute("schemeName","03".equals(type)?"CUDE-SHA384":"CUFE-SHA384");
        if(qr!=null)doc.getElementsByTagNameNS(DianInvoiceDraftGenerator.STS,"QRCode").item(0).setTextContent(qr);
        DianDocumentIdentity.child(root,DianInvoiceDraftGenerator.CBC,"Note").setTextContent("03".equals(type)?"Transcripción de factura de talonario o papel por inconveniente tecnológico del facturador.":"Contingencia DIAN: documento entregado sin validación previa; transmisión posterior pendiente.");
        var factory=TransformerFactory.newInstance();factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET,"");
        var output=new StringWriter();factory.newTransformer().transform(new DOMSource(doc),new StreamResult(output));String result=output.toString();
        if(!OfflineUblValidator.dian19().validate(result).structurallyValid())throw new IllegalArgumentException("La contingencia no superó la validación XSD.");return new Draft(result,key,type);
    }catch(RuntimeException e){throw e;}catch(Exception e){throw new IllegalArgumentException("No se pudo generar el documento de contingencia.",e);}}
}
