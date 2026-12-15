package com.posdesktop.pos.facturacion.electronica.contingency;
import com.posdesktop.pos.modelo.relacional.*;
import com.posdesktop.pos.modelo.enumeraciones.*;
import com.posdesktop.pos.repositorio.relacional.VentaRepositorio;
import com.posdesktop.pos.cierres.service.CierreDiarioAutoSyncService;
import com.posdesktop.pos.facturacion.electronica.fiscal.FiscalJson;
import com.posdesktop.pos.invoicing.domain.SaleTaxes;
import com.posdesktop.pos.ventas.api.dto.RegistrarDetalleVentaRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.time.LocalDateTime;
import java.util.*;
/** Only invoked within the transcription transaction: importing paper never creates a second current-day sale. */
@Service
public class PaperSaleImporter {
    private final VentaRepositorio sales;private final CierreDiarioAutoSyncService closings;private final FiscalJson json;
    public PaperSaleImporter(VentaRepositorio sales,CierreDiarioAutoSyncService closings,FiscalJson json){this.sales=sales;this.closings=closings;this.json=json;}
    @Transactional public Venta create(UUID requestId,LocalDateTime date,List<RegistrarDetalleVentaRequest> lines,MedioPagoVenta payment,BigDecimal received,String paper){
        if(lines==null||lines.isEmpty()||lines.size()>500||payment==null)throw new IllegalArgumentException("Transcribe los artículos, sus tributos y el medio de pago del papel.");
        var sale=new Venta();sale.setNumeroVenta("CTG-"+requestId.toString().replace("-",""));sale.setFechaVenta(date);sale.setMedioPago(payment);sale.setObservacion("Transcripción de contingencia: "+paper);
        int order=1;for(var input:lines){if(input==null||input.descripcion()==null||input.descripcion().isBlank()||input.descripcion().length()>200||input.cantidad()==null||input.valorUnitario()==null)throw new IllegalArgumentException("Artículo (hasta 200 caracteres), cantidad y precio obligatorios.");var taxes=SaleTaxes.validate(input.tributos());if(taxes.isEmpty())throw new IllegalArgumentException("Clasifica los tributos de cada artículo, incluso exento o excluido.");
            var line=DetalleVenta.crearDetalleManual(order++,input.descripcion(),input.cantidad().setScale(3,RoundingMode.HALF_UP),input.valorUnitario().setScale(2,RoundingMode.HALF_UP));
            if(line.getCantidad().signum()<=0||line.getPrecioUnitario().signum()<=0)throw new IllegalArgumentException("Cantidad y precio deben ser positivos.");line.setTributosJson(json.write(taxes));line.setImpuesto(SaleTaxes.tax(line.getCantidad(),line.getPrecioUnitario(),taxes));line.recalcularTotales();sale.agregarDetalle(line);
        }
        BigDecimal paid=received==null?sale.getTotal():received.setScale(2,RoundingMode.HALF_UP);if(paid.compareTo(sale.getTotal())<0)throw new IllegalArgumentException("El monto recibido no puede ser inferior al total del papel.");
        sale.setMontoManualInformado(sale.getTotal());sale.setMontoRecibido(paid);sale.setCambioEntregado(paid.subtract(sale.getTotal()));var saved=sales.saveAndFlush(sale);closings.sincronizarSiCierreDelDiaYaExiste(date.toLocalDate());return saved;
    }
}
