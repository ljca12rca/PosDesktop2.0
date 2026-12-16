package com.posdesktop.pos.ventas.service;
import com.posdesktop.pos.articulos.service.SugerenciasArticulosService;
import com.posdesktop.pos.cierres.service.CierreDiarioAutoSyncService;
import com.posdesktop.pos.invoicing.domain.FiscalInvoice;
import com.posdesktop.pos.modelo.relacional.Venta;
import com.posdesktop.pos.repositorio.relacional.*;
import com.posdesktop.pos.ventas.api.dto.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class VentasTaxIntegrationTest {
    @Test void taxCapturedByCashierIsPersistedAndIncludedInChangeAndClosingAmounts(){
        var sales=mock(VentaRepositorio.class);var closing=mock(CierreDiarioRepositorio.class);var sync=mock(CierreDiarioAutoSyncService.class);
        when(sales.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));
        var service=new VentasService(sales,closing,sync,mock(SugerenciasArticulosService.class),"VTA");
        var vat=new FiscalInvoice.Tax(FiscalInvoice.Treatment.TAXED,"01","IVA",new BigDecimal("19"));
        var excluded=new FiscalInvoice.Tax(FiscalInvoice.Treatment.EXCLUDED,"01","IVA",BigDecimal.ZERO);
        var request=new RegistrarVentaManualRequest(List.of(new RegistrarDetalleVentaRequest("Gravado",BigDecimal.ONE,new BigDecimal("100"),List.of(vat)),new RegistrarDetalleVentaRequest("Excluido",BigDecimal.ONE,new BigDecimal("50"),List.of(excluded))),new BigDecimal("200"),null,null);
        var result=service.registrarVentaManual(request);assertEquals(0,new BigDecimal("169.00").compareTo(result.total()));assertEquals(new BigDecimal("31.00"),result.cambioEntregado());
        var captured=org.mockito.ArgumentCaptor.forClass(Venta.class);verify(sales).saveAndFlush(captured.capture());var sale=captured.getValue();
        assertEquals(0,new BigDecimal("19.00").compareTo(sale.getImpuestoTotal()));assertTrue(sale.getDetalles().getFirst().getTributosJson().contains("IVA"));assertEquals(List.of(vat),result.detalles().getFirst().tributos());
        verify(sync).sincronizarSiCierreDelDiaYaExiste(any());
    }
    @Test void legacyRequestWithoutTaxesRemainsUnclassified(){
        var sales=mock(VentaRepositorio.class);when(sales.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));
        var service=new VentasService(sales,mock(CierreDiarioRepositorio.class),mock(CierreDiarioAutoSyncService.class),mock(SugerenciasArticulosService.class),"VTA");
        var result=service.registrarVentaManual(new RegistrarVentaManualRequest(List.of(new RegistrarDetalleVentaRequest("Normal",BigDecimal.ONE,BigDecimal.TEN)),null,null,null));
        assertEquals(0,new BigDecimal("10.00").compareTo(result.total()));assertTrue(result.detalles().getFirst().tributos().isEmpty());
    }
}
