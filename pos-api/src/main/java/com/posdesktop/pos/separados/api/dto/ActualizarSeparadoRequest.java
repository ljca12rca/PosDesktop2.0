package com.posdesktop.pos.separados.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record ActualizarSeparadoRequest(
        @NotBlank @Size(max = 160) String cliente,
        @Size(max = 40) String telefonoCliente,
        @Email @Size(max = 120) String correoCliente,
        @NotBlank @Size(max = 200) String descripcionArticulos,
        @NotNull @DecimalMin("0.01") BigDecimal valorTotal,
        @Size(max = 500) String observacion,
        @NotNull BigDecimal valorTotalOriginal
) { }
