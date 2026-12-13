package com.posdesktop.pos.separados.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.posdesktop.pos.modelo.enumeraciones.EstadoSeparado;
import com.posdesktop.pos.modelo.relacional.AbonoSeparado;
import com.posdesktop.pos.modelo.relacional.Separado;
import com.posdesktop.pos.modelo.relacional.UsuarioSistema;
import com.posdesktop.pos.repositorio.relacional.AbonoSeparadoRepositorio;
import com.posdesktop.pos.repositorio.relacional.SeparadoRepositorio;
import com.posdesktop.pos.separados.api.dto.ActualizarSeparadoRequest;
import com.posdesktop.pos.ventas.service.VentasService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class SeparadosEdicionServiceTest {
    private final SeparadoRepositorio separados = mock(SeparadoRepositorio.class);
    private final AbonoSeparadoRepositorio abonos = mock(AbonoSeparadoRepositorio.class);
    private final VentasService ventas = mock(VentasService.class);
    private final SeparadosService service = new SeparadosService(separados, abonos, ventas, null, null, null);
    private final UUID id = UUID.randomUUID();
    private Separado separado;
    private AbonoSeparado pago;

    @BeforeEach
    void preparar() {
        separado = new Separado();
        ReflectionTestUtils.setField(separado, "id", id);
        separado.setNumeroSeparado("SEP-1");
        separado.setNombreCliente("Cliente anterior");
        separado.setDescripcionArticulo("Artículo anterior");
        separado.setValorTotal(new BigDecimal("100000"));
        pago = new AbonoSeparado();
        ReflectionTestUtils.setField(pago, "id", UUID.randomUUID());
        pago.setMontoAbono(new BigDecimal("30000"));
        UsuarioSistema responsable = new UsuarioSistema();
        responsable.setNombreCompleto("Responsable original");
        pago.setResponsableUsuario(responsable);
        separado.setResponsableUsuario(responsable);
        separado.agregarAbono(pago);
        when(separados.findForUpdate(id)).thenReturn(Optional.of(separado));
        when(separados.findById(id)).thenReturn(Optional.of(separado));
        when(separados.saveAndFlush(separado)).thenReturn(separado);
        when(abonos.findBySeparadoIdOrderByNumeroAbonoAsc(id)).thenReturn(List.of(pago));
    }

    private ActualizarSeparadoRequest request(String total, String original) {
        return new ActualizarSeparadoRequest("  Cliente actualizado  ", " 3001234567 ", " cliente@example.test ",
                "Artículo actualizado", new BigDecimal(total), "Observación", new BigDecimal(original));
    }

    @Test
    void guardaContactosYLosDevuelveSinCrearVentasNiCambiarAbonos() {
        var result = service.actualizarSeparado(id, request("120000", "100000"));
        assertThat(result.cliente()).isEqualTo("Cliente actualizado");
        assertThat(result.telefonoCliente()).isEqualTo("3001234567");
        assertThat(result.correoCliente()).isEqualTo("cliente@example.test");
        assertThat(result.saldoPendiente()).isEqualByComparingTo("90000");
        assertThat(result.totalAbonado()).isEqualByComparingTo("30000");
        assertThat(separado.getAbonos()).containsExactly(pago);
        assertThat(separado.getResponsableUsuario().getNombreCompleto()).isEqualTo("Responsable original");
        assertThat(result.numeroSeparado()).isEqualTo("SEP-1");
        assertThat(service.consultarSeparado(id).correoCliente()).isEqualTo("cliente@example.test");
        verifyNoInteractions(ventas);
    }

    @Test
    void rechazaTotalMenorALosAbonosYEdicionesSobreUnTotalDesactualizado() {
        assertThatThrownBy(() -> service.actualizarSeparado(id, request("20000", "100000")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("abonado");
        assertThatThrownBy(() -> service.actualizarSeparado(id, request("120000", "90000")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cambió");
        verify(separados, never()).saveAndFlush(any());
    }

    @Test
    void pagarElTotalConservaLaSumaDeAbonosYMarcaPagado() {
        var result = service.actualizarSeparado(id, request("30000", "100000"));
        assertThat(result.estado()).isEqualTo("PAGADO");
        assertThat(result.saldoPendiente()).isEqualByComparingTo("0");
        assertThat(result.totalAbonado()).isEqualByComparingTo("30000");
    }

    @Test
    void enSeparadosCerradosPermiteCorregirContactosSinCambiarElTotalNiElEstado() {
        for (var state : List.of(EstadoSeparado.PAGADO, EstadoSeparado.ENTREGADO, EstadoSeparado.CANCELADO)) {
            separado.setEstado(state);
            assertThatThrownBy(() -> service.actualizarSeparado(id, request("120000", "100000")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("activo");
            assertThat(service.actualizarSeparado(id, request("100000", "100000")).estado()).isEqualTo(state.name());
        }
        verifyNoInteractions(ventas);
    }
}
