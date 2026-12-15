package com.posdesktop.pos.clientes.api.dto;

public record ClienteElectronicoResponse(
        String id, String tipoIdentificacion, String tipoPersona, String identificacion, String digitoVerificacion,
        String razonSocial, String primerNombre, String segundoNombre, String primerApellido, String segundoApellido,
        String email, String telefono, String direccion, String ciudadCodigoDane,
        String departamentoCodigoDane, String paisCodigo, String responsabilidadesFiscales, String regimenTributario
) {
    public ClienteElectronicoResponse(String id, String tipoIdentificacion, String tipoPersona, String identificacion, String digitoVerificacion, String razonSocial, String primerNombre, String segundoNombre, String primerApellido, String segundoApellido, String email, String telefono, String direccion, String ciudadCodigoDane, String departamentoCodigoDane, String paisCodigo) { this(id,tipoIdentificacion,tipoPersona,identificacion,digitoVerificacion,razonSocial,primerNombre,segundoNombre,primerApellido,segundoApellido,email,telefono,direccion,ciudadCodigoDane,departamentoCodigoDane,paisCodigo,null,null); }
 }
