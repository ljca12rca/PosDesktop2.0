package com.posdesktop.pos.facturacion.electronica.infraestructura.dataico;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.posdesktop.pos.facturacion.electronica.config.DataicoProperties;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class DataicoConsultaTerceroTest {
    private final DataicoProperties config = new DataicoProperties(true, "https://dataico.example.test", "account",
            "token-ficticio", null, "FEE", "1", "1", true, "PRUEBAS", Duration.ofSeconds(7), Duration.ofSeconds(25));

    @Test
    void tipoExplicitoHaceUnaConsultaConTimeoutsCortosYSinAfectarOtrasOperaciones() {
        var builder = RestClient.builder().baseUrl(config.baseUrl());
        var server = MockRestServiceServer.bindTo(builder).build();
        AtomicReference<DataicoProperties> transport = new AtomicReference<>();
        var provider = new DataicoFacturacionElectronicaProvider(new DataicoInvoiceMapper(config), () -> config,
                current -> { transport.set(current); return builder.build(); });
        server.expect(requestTo(config.baseUrl() + "/dian_terceros?identification_type=NIT&identification=900123456"))
                .andRespond(withSuccess("{\"data\":{\"company_name\":\"Empresa de prueba\"}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(config.baseUrl() + "/invoices?number=FEE1"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        var result = provider.consultarTerceroDian("NIT", "900123456");
        assertThat(result.tipoIdentificacion()).isEqualTo("NIT");
        assertThat(result.identificacion()).isEqualTo("900123456");
        assertThat(transport.get().connectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(transport.get().readTimeout()).isEqualTo(Duration.ofSeconds(5));
        provider.consultarFactura("FEE1");
        assertThat(transport.get().connectTimeout()).isEqualTo(Duration.ofSeconds(7));
        assertThat(transport.get().readTimeout()).isEqualTo(Duration.ofSeconds(25));
        server.verify();
    }

    @Test
    void consultaAutomaticaNoRecorreLosDoceTiposSiFallaLaRedOLaAutenticacion() {
        for (boolean timeout : new boolean[]{true, false}) {
            var builder = RestClient.builder().baseUrl(config.baseUrl());
            var server = MockRestServiceServer.bindTo(builder).build();
            var expectation = server.expect(requestTo(config.baseUrl() + "/dian_terceros?identification_type=CC&identification=123456"));
            if (timeout) expectation.andRespond(request -> { throw new java.net.SocketTimeoutException("timeout simulado"); });
            else expectation.andRespond(withStatus(HttpStatus.UNAUTHORIZED));
            var provider = new DataicoFacturacionElectronicaProvider(builder.build(), config, new DataicoInvoiceMapper(config));
            assertThatThrownBy(() -> provider.consultarTerceroDian("123456")).isInstanceOf(DataicoApiException.class);
            server.verify();
        }
    }
}
