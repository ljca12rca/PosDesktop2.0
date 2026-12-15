package com.posdesktop.pos.invoicing.domain;

import java.math.BigDecimal;
import java.util.List;

/** One calculation for the cashier, persisted commercial amounts and fiscal XML. Prices exclude taxes. */
public final class SaleTaxes {
    public static final List<FiscalInvoice.Tax> WITHOUT_TAXES =
            List.of(new FiscalInvoice.Tax(FiscalInvoice.Treatment.EXCLUDED, "01", "IVA", BigDecimal.ZERO));

    private SaleTaxes() { }
    public static List<FiscalInvoice.Tax> validate(List<FiscalInvoice.Tax> taxes) {
        if (taxes == null || taxes.isEmpty()) return List.of(); // Legacy sales remain unclassified.
        if (taxes.size() > 6) throw new IllegalArgumentException("Máximo seis tributos por artículo.");
        for (var t : taxes) {
            String name = switch (t.schemeId()) {
                case "01" -> "IVA"; case "03" -> "ICA"; case "04" -> "INC"; case "35" -> "ICUI";
                default -> throw new IllegalArgumentException("Este tributo requiere un cálculo específico y aún no está disponible en ventas.");
            };
            if (!name.equals(t.schemeName()) || t.perUnit() != null || t.percent().compareTo(new BigDecimal("100")) > 0)
                throw new IllegalArgumentException("Revisa el nombre y la tarifa porcentual del tributo.");
            if("04".equals(t.schemeId()))new com.posdesktop.pos.invoicing.domain.dian.DianCatalogs().require("inc-rate",t.percent().toPlainString());
            if("35".equals(t.schemeId()))new com.posdesktop.pos.invoicing.domain.dian.DianCatalogs().require("icui-"+java.time.LocalDate.now(java.time.ZoneId.of("America/Bogota")).getYear(),t.percent().toPlainString());
            if (!"01".equals(t.schemeId()) && t.treatment() != FiscalInvoice.Treatment.TAXED)
                throw new IllegalArgumentException("Clasifica exento o excluido mediante IVA.");
            if ("01".equals(t.schemeId()) && t.treatment() == FiscalInvoice.Treatment.TAXED
                    && t.percent().compareTo(new BigDecimal("19")) != 0 && t.percent().compareTo(new BigDecimal("5")) != 0)
                throw new IllegalArgumentException("Selecciona IVA del 5 % o del 19 %.");
        }
        line(BigDecimal.ONE, BigDecimal.ONE, taxes);
        return List.copyOf(taxes);
    }
    public static InvoiceCalculator.LineAmounts line(BigDecimal quantity, BigDecimal price, List<FiscalInvoice.Tax> taxes) {
        var effective = taxes == null || taxes.isEmpty()
                ? WITHOUT_TAXES : taxes;
        return new InvoiceCalculator().calculateLine(new FiscalInvoice.Line("1","Artículo",quantity,"94",price,
                BigDecimal.ZERO,BigDecimal.ZERO,effective));
    }
    public static BigDecimal tax(BigDecimal quantity, BigDecimal price, List<FiscalInvoice.Tax> taxes) {
        return line(quantity,price,taxes).taxes().stream().map(InvoiceCalculator.TaxAmount::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    public static BigDecimal total(BigDecimal quantity, BigDecimal price, List<FiscalInvoice.Tax> taxes) {
        return line(quantity,price,taxes).net().add(tax(quantity,price,taxes));
    }
}
