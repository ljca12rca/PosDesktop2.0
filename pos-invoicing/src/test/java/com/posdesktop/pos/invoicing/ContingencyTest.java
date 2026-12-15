package com.posdesktop.pos.invoicing;
import static org.junit.jupiter.api.Assertions.*;
import com.posdesktop.pos.invoicing.domain.*;
import com.posdesktop.pos.invoicing.domain.dian.*;
import com.posdesktop.pos.invoicing.infrastructure.xml.*;
import com.posdesktop.pos.invoicing.infrastructure.transport.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
class ContingencyTest {
 @Test void paperCudeMatchesOfficialAnexo19VectorAndDependsOnPinOnly(){
  var input=new DianIdentifiers.CufeInput("8110007871","2019-02-20","16:46:55-05:00",new BigDecimal("235.28"),new BigDecimal("19.00"),BigDecimal.ZERO,new BigDecimal("8.28"),new BigDecimal("262.56"),"900373076","8355990","2");
  try(var secret=new DianSecrets("unused".toCharArray(),"12345".toCharArray())){assertEquals("955327eb55f8bdf16d069358a063d87e1577a292cb088ec186ed60bbc38e750b7b3980659b278ead789b95f9c51a9ef7",DianIdentifiers.cude(input,secret));}
 }
 @Test void outagePreservesCufeAndOriginalXmlAndBuildsNoInventedResponse(){
  String original=XadesSignatureTest.draft();var before=DianDocumentIdentity.read(original);var draft=new DianContingencyGenerator().dianOutage(original);var after=DianDocumentIdentity.read(draft.xml());assertEquals("04",draft.typeCode());assertEquals(before,after);assertEquals("01",DianDocumentIdentity.typeCode(original));assertTrue(OfflineUblValidator.dian19().validate(draft.xml()).structurallyValid());
  String container=new DianAttachedDocumentGenerator().generateContingency(draft.xml(),UUID.randomUUID(),Instant.now());var validation=OfflineUblValidator.dian19Container().validate(container);assertTrue(validation.structurallyValid(),validation.toString());assertFalse(container.contains("<cac:ResultOfVerification"));assertFalse(container.contains("<ApplicationResponse"));assertTrue(container.contains("SIN VALIDEZ FISCAL"));
  assertThrows(IllegalArgumentException.class,()->new DianAttachedDocumentGenerator().generateContingency(original,UUID.randomUUID(),Instant.now()));
 }
 @Test void paperTranscriptionUsesCudeAndBothTypesRemainValidUbl(){
  var original=InvoiceFixtures.invoice(List.of(InvoiceFixtures.line("100","19",FiscalInvoice.Treatment.TAXED)),"119");var p=original.issuer();var issuer=new FiscalInvoice.Party("31","860324218","1",p.name(),p.taxResponsibilities(),p.taxSchemeId(),p.taxSchemeName(),p.address());
  var invoice=new FiscalInvoice(original.sourceSaleId(),original.number(),original.issuedAt(),original.currency(),issuer,issuer,new FiscalInvoice.Numbering("PRUEBA","18760000001",java.time.LocalDate.of(2026,1,1),java.time.LocalDate.of(2026,12,31),1,100),original.payment(),original.lines(),original.declaredPayable());
  var profile=new DianProfile(DianProfile.Environment.TEST,UUID.randomUUID(),"860324218","1","1","1","1");try(var secret=new DianSecrets("TEST-TECH".toCharArray(),"TEST-PIN".toCharArray())){
   var draft=new DianContingencyGenerator().paper(invoice,profile,secret);assertEquals("03",DianDocumentIdentity.typeCode(draft.xml()));assertTrue(draft.xml().contains("CUDE-SHA384"));assertEquals(DianIdentifiers.cude(invoice,new InvoiceCalculator().calculate(invoice),profile,secret),draft.key());assertTrue(OfflineUblValidator.dian19().validate(draft.xml()).structurallyValid());
  }
 }
 @Test void synchronousResponseIsCorrelatedAndCannotBeMistakenForAsyncReceipt(){
  String key="a".repeat(96),file="fv.xml";String body=DianTransportTest.status("00",true,key,file,"").replace("GetStatusZip","SendBillSync").replace("<r:DianResponse>","").replace("</r:DianResponse>","");var parser=new DianSoapResponseParser();assertEquals(DianSoapResponseParser.State.ACCEPTED,parser.status(body,"SendBillSync",key,file).state());assertEquals(DianSoapResponseParser.State.UNKNOWN,parser.status(body,"SendBillSync","b".repeat(96),file).state());
 }
}
