package com.posdesktop.pos.ventas.api.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record DetalleVentaResponse(
        UUID id,
        int orden,
        String descripcion,
        BigDecimal cantidad,
        BigDecimal valorUnitario,
        BigDecimal subtotal,
        BigDecimal total,
        java.util.List<com.posdesktop.pos.invoicing.domain.FiscalInvoice.Tax> tributos,
        BigDecimal impuesto
) {
    public DetalleVentaResponse(UUID id,int orden,String descripcion,BigDecimal cantidad,BigDecimal valorUnitario,BigDecimal subtotal,BigDecimal total) {
        this(id,orden,descripcion,cantidad,valorUnitario,subtotal,total,java.util.List.of(),BigDecimal.ZERO);
    }
}
