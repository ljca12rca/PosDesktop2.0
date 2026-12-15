package com.posdesktop.pos.invoicing;
import com.posdesktop.pos.invoicing.domain.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SaleTaxesTest {
    FiscalInvoice.Tax vat(String rate){return new FiscalInvoice.Tax(FiscalInvoice.Treatment.TAXED,"01","IVA",new BigDecimal(rate));}
    @Test void computesMixedProductsWithoutTreatingTheEnteredPriceAsTaxIncluded(){
        assertEquals(new BigDecimal("23800.00"),SaleTaxes.total(new BigDecimal("2"),new BigDecimal("10000"),SaleTaxes.validate(List.of(vat("19")))));
        assertEquals(new BigDecimal("10500.00"),SaleTaxes.total(BigDecimal.ONE,new BigDecimal("10000"),List.of(vat("5"))));
        for(var treatment:List.of(FiscalInvoice.Treatment.EXEMPT,FiscalInvoice.Treatment.EXCLUDED))assertEquals(new BigDecimal("10000.00"),SaleTaxes.total(BigDecimal.ONE,new BigDecimal("10000"),SaleTaxes.validate(List.of(new FiscalInvoice.Tax(treatment,"01","IVA",BigDecimal.ZERO)))));
    }
    @Test void roundsEachTaxAndSupportsMultiplePercentageTaxes(){
        var taxes=SaleTaxes.validate(List.of(vat("19"),new FiscalInvoice.Tax(FiscalInvoice.Treatment.TAXED,"03","ICA",new BigDecimal("0.966"))));
        assertEquals(new BigDecimal("19.97"),SaleTaxes.tax(BigDecimal.ONE,new BigDecimal("100.01"),taxes));
        assertEquals(new BigDecimal("119.98"),SaleTaxes.total(BigDecimal.ONE,new BigDecimal("100.01"),taxes));
    }
    @Test void rejectsContradictoryOrUnsupportedClassifications(){
        assertThrows(IllegalArgumentException.class,()->SaleTaxes.validate(List.of(vat("19"),vat("5"))));
        assertThrows(IllegalArgumentException.class,()->SaleTaxes.validate(List.of(vat("19"),new FiscalInvoice.Tax(FiscalInvoice.Treatment.EXCLUDED,"01","IVA",BigDecimal.ZERO))));
        assertThrows(IllegalArgumentException.class,()->SaleTaxes.validate(List.of(vat("10"))));
        assertThrows(IllegalArgumentException.class,()->SaleTaxes.validate(List.of(new FiscalInvoice.Tax(FiscalInvoice.Treatment.TAXED,"XX","Otro",BigDecimal.ONE))));
        assertTrue(SaleTaxes.validate(null).isEmpty()); // Legacy is not silently assigned EXEMPT/EXCLUDED.
    }
}
