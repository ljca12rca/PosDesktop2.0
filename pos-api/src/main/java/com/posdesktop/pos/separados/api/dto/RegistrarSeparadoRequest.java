package com.posdesktop.pos.separados.api.dto;

import com.posdesktop.pos.modelo.enumeraciones.MedioPagoVenta;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record RegistrarSeparadoRequest(
        @NotBlank(message = "El cliente es obligatorio.")
        String cliente,
        String telefonoCliente,
        @NotBlank(message = "La descripcion de los articulos es obligatoria.")
        String descripcionArticulos,
        @NotNull(message = "El valor total es obligatorio.")
        @DecimalMin(value = "0.01", message = "El valor total debe ser mayor a cero.")
        BigDecimal valorTotal,
        @NotNull(message = "El abono inicial es obligatorio.")
        @DecimalMin(value = "20000.00", message = "El abono inicial minimo es de 20.000 COP.")
        BigDecimal abonoInicial,
        String observacion,
        MedioPagoVenta medioPago,
        @Email(message = "El correo del cliente no es válido.")
        @Size(max = 120, message = "El correo admite hasta 120 caracteres.")
        String correoCliente
) {
}
