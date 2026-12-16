package com.posdesktop.pos.ventas.service;

import com.posdesktop.pos.cierres.service.CierreDiarioAutoSyncService;
import com.posdesktop.pos.articulos.service.SugerenciasArticulosService;
import com.posdesktop.pos.modelo.relacional.CierreDiario;
import com.posdesktop.pos.modelo.enumeraciones.EstadoCierreDiario;
import com.posdesktop.pos.modelo.enumeraciones.MedioPagoVenta;
import com.posdesktop.pos.modelo.enumeraciones.OrigenVenta;
import com.posdesktop.pos.modelo.relacional.DetalleVenta;
import com.posdesktop.pos.modelo.relacional.Venta;
import com.posdesktop.pos.repositorio.relacional.CierreDiarioRepositorio;
import com.posdesktop.pos.repositorio.relacional.VentaRepositorio;
import com.posdesktop.pos.shared.exception.ResourceNotFoundException;
import com.posdesktop.pos.ventas.api.dto.DetalleVentaResponse;
import com.posdesktop.pos.ventas.api.dto.MovimientoVentaResponse;
import com.posdesktop.pos.ventas.api.dto.RegistrarDetalleVentaRequest;
import com.posdesktop.pos.ventas.api.dto.RegistrarVentaManualRequest;
import com.posdesktop.pos.ventas.api.dto.VentaRegistradaResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;

@Service
public class VentasService {

    private static final DateTimeFormatter NUMERO_DIA = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final VentaRepositorio ventaRepositorio;
    private final CierreDiarioRepositorio cierreDiarioRepositorio;
    private final CierreDiarioAutoSyncService cierreDiarioAutoSyncService;
    private final SugerenciasArticulosService sugerenciasArticulosService;
    private final String localSalesPrefix;

    public VentasService(
            VentaRepositorio ventaRepositorio,
            CierreDiarioRepositorio cierreDiarioRepositorio,
            CierreDiarioAutoSyncService cierreDiarioAutoSyncService,
            @Value("${pos.ventas.local-prefix:VTA}") String localSalesPrefix
    ) {
        this(ventaRepositorio, cierreDiarioRepositorio, cierreDiarioAutoSyncService, null, localSalesPrefix);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public VentasService(
            VentaRepositorio ventaRepositorio,
            CierreDiarioRepositorio cierreDiarioRepositorio,
            CierreDiarioAutoSyncService cierreDiarioAutoSyncService,
            SugerenciasArticulosService sugerenciasArticulosService,
            @Value("${pos.ventas.local-prefix:VTA}") String localSalesPrefix
    ) {
        this.ventaRepositorio = ventaRepositorio;
        this.cierreDiarioRepositorio = cierreDiarioRepositorio;
        this.cierreDiarioAutoSyncService = cierreDiarioAutoSyncService;
        this.sugerenciasArticulosService = sugerenciasArticulosService;
        this.localSalesPrefix = localSalesPrefix == null || localSalesPrefix.isBlank() ? "VTA" : localSalesPrefix.trim();
    }

    @Transactional
    public VentaRegistradaResponse registrarVentaManual(RegistrarVentaManualRequest request) {
        LocalDate fechaOperacion = LocalDate.now();
        CierreDiario cierreDelDia = validarPermisoVentaMismoDia(fechaOperacion);

        Venta venta = new Venta();
        venta.setNumeroVenta(generarNumeroVenta(fechaOperacion));
        venta.setObservacion(request.observacion());
        venta.setMedioPago(normalizarMedioPago(request.medioPago()));

        int orden = 1;
        for (RegistrarDetalleVentaRequest detalleRequest : request.detalles()) {
            DetalleVenta detalle = DetalleVenta.crearDetalleManual(
                    orden++,
                    detalleRequest.descripcion(),
                    normalizarCantidad(detalleRequest.cantidad()),
                    normalizarDinero(detalleRequest.valorUnitario())
            );
            var taxes = com.posdesktop.pos.invoicing.domain.SaleTaxes.validate(detalleRequest.tributos());
            if (!taxes.isEmpty()) {
                detalle.setTributosJson(new com.posdesktop.pos.facturacion.electronica.fiscal.FiscalJson().write(taxes));
                detalle.setImpuesto(com.posdesktop.pos.invoicing.domain.SaleTaxes.tax(detalle.getCantidad(),detalle.getPrecioUnitario(),taxes));
                detalle.recalcularTotales();
            }
            venta.agregarDetalle(detalle);
        }

        // Catalogo auxiliar: conservar importes, tributos y tipo MANUAL del detalle.
        // Orden estable para que cajas concurrentes inserten nombres en el mismo orden.
        if (sugerenciasArticulosService != null) {
            venta.getDetalles().stream().sorted(java.util.Comparator.comparing(detalle -> detalle.getDescripcion()
                            .trim().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT)))
                    .forEach(detalle -> detalle.setArticulo(sugerenciasArticulosService.aprender(
                            detalle.getDescripcion(), detalle.getPrecioUnitario())));
        }
        return mapearVenta(guardarVenta(venta, fechaOperacion, cierreDelDia, request.montoRecibido()));
    }

    @Transactional
    public Venta registrarVentaSeparado(
            String descripcion,
            BigDecimal valorAbono,
            String observacion,
            MedioPagoVenta medioPago
    ) {
        LocalDate fechaOperacion = LocalDate.now();
        CierreDiario cierreDelDia = validarPermisoVentaMismoDia(fechaOperacion);

        Venta venta = new Venta();
        venta.setNumeroVenta(generarNumeroVenta(fechaOperacion));
        venta.setOrigen(OrigenVenta.SEPARADO);
        venta.setObservacion(observacion);
        venta.setMedioPago(normalizarMedioPago(medioPago));
        venta.agregarDetalle(DetalleVenta.crearDetalleManual(
                1,
                descripcion,
                BigDecimal.ONE,
                normalizarDinero(valorAbono)
        ));

        return guardarVenta(venta, fechaOperacion, cierreDelDia, valorAbono);
    }

    @Transactional(readOnly = true)
    public List<MovimientoVentaResponse> listarMovimientos(LocalDate fechaInicial, LocalDate fechaFinal) {
        LocalDate fechaInicioConsulta = fechaInicial == null ? LocalDate.now() : fechaInicial;
        LocalDate fechaFinConsulta = fechaFinal == null ? fechaInicioConsulta : fechaFinal;
        validarRango(fechaInicioConsulta, fechaFinConsulta);

        return ventaRepositorio.findByFechaVentaBetweenOrderByFechaVentaDesc(
                        fechaInicioConsulta.atStartOfDay(),
                        fechaFinConsulta.atTime(LocalTime.MAX)
                )
                .stream()
                .map(this::mapearMovimiento)
                .toList();
    }

    @Transactional(readOnly = true)
    public VentaRegistradaResponse consultarVenta(UUID ventaId) {
        Venta venta = ventaRepositorio.findById(ventaId)
                .orElseThrow(() -> new ResourceNotFoundException("No existe un movimiento con id " + ventaId + "."));
        return mapearVenta(venta);
    }

    @Transactional(readOnly = true)
    public List<Venta> ventasDelDia(LocalDate fechaOperacion) {
        LocalDate fecha = fechaOperacion == null ? LocalDate.now() : fechaOperacion;
        return ventaRepositorio.findByFechaVentaBetween(fecha.atStartOfDay(), fecha.atTime(LocalTime.MAX));
    }

    private String generarNumeroVenta(LocalDate fecha) {
        LocalDate fechaGeneracion = fecha == null ? LocalDate.now() : fecha;
        LocalDateTime inicio = fechaGeneracion.atStartOfDay();
        LocalDateTime fin = fechaGeneracion.atTime(LocalTime.MAX);
        long consecutivo = ventaRepositorio.countByFechaVentaBetween(inicio, fin) + 1;
        return localSalesPrefix + "-" + fechaGeneracion.format(NUMERO_DIA) + "-" + String.format("%04d", consecutivo);
    }

    private void validarRango(LocalDate fechaInicial, LocalDate fechaFinal) {
        if (fechaFinal.isBefore(fechaInicial)) {
            throw new IllegalArgumentException("La fecha final no puede ser anterior a la fecha inicial.");
        }
    }

    private CierreDiario validarPermisoVentaMismoDia(LocalDate fechaOperacion) {
        CierreDiario cierre = cierreDiarioRepositorio.findByFechaOperacion(fechaOperacion).orElse(null);
        if (cierre == null || cierre.getEstado() != EstadoCierreDiario.CERRADO) {
            return cierre;
        }

        LocalDate hoy = LocalDate.now();
        if (!fechaOperacion.equals(hoy) || !cierre.getFechaOperacion().equals(hoy)) {
            throw new IllegalArgumentException(
                    "No es posible registrar ventas porque el cierre guardado no corresponde al dia actual."
            );
        }
        return cierre;
    }

    private boolean debeSincronizarCierreGuardado(LocalDate fechaOperacion, CierreDiario cierreDelDia) {
        LocalDate hoy = LocalDate.now();
        return cierreDelDia != null
                && cierreDelDia.getEstado() == EstadoCierreDiario.CERRADO
                && fechaOperacion.equals(hoy)
                && cierreDelDia.getFechaOperacion().equals(hoy);
    }

    private void validarMontoRecibidoContraTotal(BigDecimal montoRecibido, BigDecimal totalVenta) {
        if (montoRecibido != null
                && montoRecibido.signum() > 0
                && totalVenta != null
                && montoRecibido.compareTo(totalVenta) < 0) {
            throw new IllegalArgumentException("El valor recibido no puede ser menor al valor total de la venta.");
        }
    }

    private BigDecimal calcularCambioEntregado(BigDecimal montoRecibido, BigDecimal totalVenta) {
        BigDecimal recibido = normalizarDinero(montoRecibido);
        if (recibido.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return recibido.subtract(normalizarDinero(totalVenta)).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal resolverMontoRecibido(BigDecimal montoRecibido, BigDecimal totalVenta) {
        BigDecimal recibidoNormalizado = normalizarDinero(montoRecibido);
        if (recibidoNormalizado.signum() > 0) {
            return recibidoNormalizado;
        }
        return normalizarDinero(totalVenta);
    }

    private VentaRegistradaResponse mapearVenta(Venta venta) {
        List<DetalleVentaResponse> detalles = venta.getDetalles().stream()
                .map(this::mapearDetalle)
                .toList();

        return new VentaRegistradaResponse(
                venta.getId(),
                venta.getNumeroVenta(),
                venta.getFechaVenta(),
                venta.getSubtotal(),
                venta.getTotal(),
                venta.getMontoRecibido(),
                venta.getCambioEntregado(),
                detalles.size(),
                detalles
        );
    }

    private DetalleVentaResponse mapearDetalle(DetalleVenta detalle) {
        return new DetalleVentaResponse(
                detalle.getId(),
                detalle.getOrden(),
                detalle.getDescripcion(),
                detalle.getCantidad(),
                detalle.getPrecioUnitario(),
                detalle.getSubtotal(),
                detalle.getTotal(),
                detalle.getTributosJson() == null ? List.of() : java.util.Arrays.asList(new com.posdesktop.pos.facturacion.electronica.fiscal.FiscalJson()
                        .read(detalle.getTributosJson(),com.posdesktop.pos.invoicing.domain.FiscalInvoice.Tax[].class)),
                detalle.getImpuesto()
        );
    }

    private MovimientoVentaResponse mapearMovimiento(Venta venta) {
        return new MovimientoVentaResponse(
                venta.getId(),
                venta.getNumeroVenta(),
                venta.getOrigen().name(),
                venta.getTotal(),
                venta.getMontoRecibido(),
                venta.getCambioEntregado(),
                venta.getFechaVenta(),
                normalizarMedioPago(venta.getMedioPago()).name()
        );
    }

    private BigDecimal normalizarDinero(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal normalizarCantidad(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor.setScale(3, RoundingMode.HALF_UP);
    }

    private MedioPagoVenta normalizarMedioPago(MedioPagoVenta medioPago) {
        return medioPago == null ? MedioPagoVenta.EFECTIVO : medioPago;
    }

    private Venta guardarVenta(
            Venta venta,
            LocalDate fechaOperacion,
            CierreDiario cierreDelDia,
            BigDecimal montoRecibidoInformado
    ) {
        venta.setMontoManualInformado(venta.getTotal());
        BigDecimal montoRecibido = resolverMontoRecibido(montoRecibidoInformado, venta.getTotal());
        venta.setMontoRecibido(montoRecibido);
        validarMontoRecibidoContraTotal(venta.getMontoRecibido(), venta.getTotal());
        venta.setCambioEntregado(calcularCambioEntregado(venta.getMontoRecibido(), venta.getTotal()));
        boolean cierreDelDiaYaGuardado = debeSincronizarCierreGuardado(fechaOperacion, cierreDelDia);
        if (cierreDelDiaYaGuardado) {
            venta.setEstado(com.posdesktop.pos.modelo.enumeraciones.EstadoVenta.CERRADA);
            venta.setCierreDiario(cierreDelDia);
        }

        Venta ventaGuardada = ventaRepositorio.saveAndFlush(venta);
        if (fechaOperacion.equals(LocalDate.now())) {
            cierreDiarioAutoSyncService.sincronizarSiCierreDelDiaYaExiste(fechaOperacion);
        }
        return ventaGuardada;
    }
}
