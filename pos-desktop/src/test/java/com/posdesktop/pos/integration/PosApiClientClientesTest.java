package com.posdesktop.pos.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class PosApiClientClientesTest {
    @Test
    void consultaDianEnviaElTipoSeleccionadoYEsperaUnaRespuestaDentroDelPresupuesto() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        var query = new java.util.concurrent.atomic.AtomicReference<String>();
        server.createContext("/clientes-electronicos/consulta-dian", exchange -> {
            requests.incrementAndGet();
            query.set(exchange.getRequestURI().getQuery());
            try (exchange) {
                try { Thread.sleep(4250); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); return; }
                byte[] bytes = "{\"success\":true,\"data\":{\"tipoIdentificacion\":\"CC\",\"identificacion\":\"123456\",\"primerNombre\":\"CLIENTE\"}}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var client = new PosApiClient("http://127.0.0.1:" + server.getAddress().getPort());
            assertEquals("CLIENTE", client.consultarClienteEnDian("CC", "123456").primerNombre());
            assertEquals("tipoIdentificacion=CC&identificacion=123456", query.get());
            assertEquals(1, requests.get());
        } finally { server.stop(0); }
    }

    @Test
    void seleccionaElConsumidorFinalPersistidoPorDocumentoExacto() throws IOException {
        conApiClientes("""
                {"success":true,"data":
                  {"id":"cliente-existente","tipoIdentificacion":"CC","tipoPersona":"NATURAL",
                   "identificacion":"222222222222","razonSocial":"CONSUMIDOR FINAL"}
                }
                """, cliente -> {
            PosApiClient.ClienteElectronicoResponse consumidor = cliente.buscarConsumidorFinal();
            assertEquals("cliente-existente", consumidor.id());
            assertEquals("222222222222", consumidor.identificacion());
            assertEquals("CONSUMIDOR FINAL", consumidor.nombreFactura());
        });
    }

    @Test
    void noInventaUnClienteSiNoExisteEnLaBase() throws IOException {
        conApiClientes("{\"success\":true,\"data\":null}", cliente -> {
            PosApiClient.PosApiException error = assertThrows(PosApiClient.PosApiException.class,
                    cliente::buscarConsumidorFinal);
            assertEquals("La API no devolvió un Consumidor final válido. Actualiza también la API del POS.", error.getMessage());
        });
    }

    private void conApiClientes(String respuesta, java.util.function.Consumer<PosApiClient> prueba) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/clientes-electronicos", exchange -> {
            assertEquals("/clientes-electronicos/consumidor-final", exchange.getRequestURI().getPath());
            assertEquals("POST", exchange.getRequestMethod());
            byte[] bytes = respuesta.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            prueba.accept(new PosApiClient("http://127.0.0.1:" + server.getAddress().getPort()));
        } finally {
            server.stop(0);
        }
    }
}
