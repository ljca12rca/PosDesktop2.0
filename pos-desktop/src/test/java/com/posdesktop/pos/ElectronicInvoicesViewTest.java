package com.posdesktop.pos;

import static org.junit.jupiter.api.Assertions.*;

import com.posdesktop.pos.integration.PosApiClient;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TextField;
import javafx.scene.control.PasswordField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ElectronicInvoicesViewTest {
    @BeforeAll
    static void iniciarJavaFx() throws Exception {
        CountDownLatch listo = new CountDownLatch(1);
        Platform.startup(() -> {
            Platform.setImplicitExit(false);
            listo.countDown();
        });
        assertTrue(listo.await(15, TimeUnit.SECONDS));
    }

    @Test
    void unaConsultaAnteriorNoReemplazaLosContactosRecienCargadosDelSeparado() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        var first = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/separados/id", exchange -> {
            boolean old = requests.incrementAndGet() == 1;
            if (old) {
                first.countDown();
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); }
            }
            String body = "{\"success\":true,\"data\":{\"id\":\"id\",\"numeroSeparado\":\"SEP-1\",\"cliente\":\"Cliente\","
                    + "\"telefonoCliente\":\"" + (old ? "anterior" : "3001234567") + "\",\"correoCliente\":\"cliente@example.test\","
                    + "\"estado\":\"ACTIVO\",\"valorTotal\":100000,\"totalAbonado\":30000,\"saldoPendiente\":70000,\"montoMinimoInicial\":20000,\"abonos\":[]}}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var cached = new AtomicReference<PosApiClient.SeparadoDetalleResponse>();
            Label[] labels = java.util.stream.IntStream.range(0, 7).mapToObj(i -> new Label()).toArray(Label[]::new);
            var load = fx(() -> {
                var app = new PosDesktopFxApplication();
                Field client = PosDesktopFxApplication.class.getDeclaredField("posApiClient");
                client.setAccessible(true);
                client.set(app, new PosApiClient("http://127.0.0.1:" + server.getAddress().getPort()));
                Method method = java.util.Arrays.stream(PosDesktopFxApplication.class.getDeclaredMethods())
                        .filter(value -> value.getName().equals("loadLayawayDetail")).findFirst().orElseThrow();
                method.setAccessible(true);
                Runnable reload = () -> {
                    try {
                        method.invoke(app, "id", new AtomicReference<>("id"), cached, labels[0], labels[1], labels[2],
                                labels[3], labels[4], labels[5], labels[6], new javafx.scene.control.ProgressBar(), new Label());
                    } catch (ReflectiveOperationException error) { throw new RuntimeException(error); }
                };
                reload.run();
                return reload;
            });
            assertTrue(first.await(5, TimeUnit.SECONDS));
            fx(() -> { load.run(); return null; });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (cached.get() == null && System.nanoTime() < deadline) Thread.sleep(20);
            assertEquals("3001234567", cached.get().telefonoCliente());
            release.countDown();
            Thread.sleep(200);
            assertEquals("3001234567", fx(() -> labels[2].getText()));
        } finally {
            release.countDown();
            server.stop(0);
            executor.close();
        }
    }

    @Test
    void editarSeparadoPrecargaContactosYGuardaSinPerderTelefonoNiCorreo() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var payload = new AtomicReference<String>();
        var saved = new AtomicReference<PosApiClient.SeparadoDetalleResponse>();
        var window = new AtomicReference<javafx.stage.Stage>();
        server.createContext("/separados/sep-id", exchange -> {
            payload.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = """
                    {"success":true,"data":{"id":"sep-id","numeroSeparado":"SEP-1","cliente":"Cliente editado",
                    "telefonoCliente":"3019999999","correoCliente":"nuevo@example.test","descripcionArticulos":"Artículo",
                    "estado":"ACTIVO","valorTotal":120000,"totalAbonado":30000,"saldoPendiente":90000,"abonos":[]}}
                    """.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try {
            fx(() -> {
                var app = new PosDesktopFxApplication();
                Field client = PosDesktopFxApplication.class.getDeclaredField("posApiClient");
                client.setAccessible(true);
                client.set(app, new PosApiClient("http://127.0.0.1:" + server.getAddress().getPort()));
                Field session = PosDesktopFxApplication.class.getDeclaredField("authenticatedSession");
                session.setAccessible(true);
                session.set(app, new PosApiClient.AuthSessionResponse("token", null, "user", "editor", "Editor",
                        java.util.List.of(), java.util.List.of("SEPARADOS_EDIT")));
                var detail = new PosApiClient.SeparadoDetalleResponse("sep-id", "SEP-1", "Cliente", "3001234567", "Artículo",
                        "ACTIVO", new java.math.BigDecimal("100000"), new java.math.BigDecimal("20000"),
                        new java.math.BigDecimal("30000"), new java.math.BigDecimal("70000"), LocalDate.now(), null,
                        "Observación", java.util.List.of(), "original@example.test");
                Method show = PosDesktopFxApplication.class.getDeclaredMethod("showEditLayawayWindow", javafx.stage.Window.class,
                        PosApiClient.SeparadoDetalleResponse.class, java.util.function.Consumer.class);
                show.setAccessible(true);
                show.invoke(app, null, detail, (java.util.function.Consumer<PosApiClient.SeparadoDetalleResponse>) saved::set);
                var stage = javafx.stage.Window.getWindows().stream().filter(javafx.stage.Stage.class::isInstance)
                        .map(javafx.stage.Stage.class::cast).filter(value -> value.getTitle().equals("Editar separado"))
                        .findFirst().orElseThrow();
                window.set(stage);
                var root = stage.getScene().getRoot();
                root.applyCss(); root.layout();
                assertEquals("3001234567", ((TextField) root.lookup("#layaway-edit-phone")).getText());
                assertEquals("original@example.test", ((TextField) root.lookup("#layaway-edit-email")).getText());
                guardarImagen(root.snapshot(null, null), "layaway-edit-form");
                ((TextField) root.lookup("#layaway-edit-customer")).setText("Cliente editado");
                ((TextField) root.lookup("#layaway-edit-phone")).setText("3019999999");
                ((TextField) root.lookup("#layaway-edit-email")).setText("nuevo@example.test");
                ((TextField) root.lookup("#layaway-edit-total")).setText("120000");
                ((Button) root.lookup("#layaway-edit-save")).fire();
                return null;
            });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (saved.get() == null && System.nanoTime() < deadline) Thread.sleep(30);
            assertNotNull(saved.get());
            assertEquals("3019999999", saved.get().telefonoCliente());
            assertEquals("nuevo@example.test", saved.get().correoCliente());
            var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(payload.get());
            assertEquals("nuevo@example.test", json.get("correoCliente").asText());
            assertEquals(new java.math.BigDecimal("100000"), json.get("valorTotalOriginal").decimalValue());
        } finally {
            server.stop(0);
            if (window.get() != null) fx(() -> { window.get().hide(); return null; });
        }
    }

    @Test
    void muestraContactosDelSeparadoYLimpiaLosDatosAlCambiarLaSeleccion() throws Exception {
        fx(() -> {
            var app = new PosDesktopFxApplication();
            var detail = new PosApiClient.SeparadoDetalleResponse("id", "SEP-1", "Cliente", "3001234567",
                    "Artículo", "ACTIVO", java.math.BigDecimal.TEN, java.math.BigDecimal.ZERO,
                    java.math.BigDecimal.ZERO, java.math.BigDecimal.TEN, LocalDate.now(), null,
                    null, java.util.List.of(), "cliente@example.test");
            Label[] labels = java.util.stream.IntStream.range(0, 7).mapToObj(i -> new Label()).toArray(Label[]::new);
            Method update = java.util.Arrays.stream(PosDesktopFxApplication.class.getDeclaredMethods())
                    .filter(method -> method.getName().equals("updateLayawayProfile")).findFirst().orElseThrow();
            update.setAccessible(true);
            Object[] arguments = {detail, labels[0], labels[1], labels[2], labels[3], labels[4], labels[5], labels[6],
                    new javafx.scene.control.ProgressBar(), new Label()};
            update.invoke(app, arguments);
            assertEquals("3001234567", labels[2].getText());
            assertEquals("cliente@example.test", labels[3].getText());
            arguments[0] = null;
            update.invoke(app, arguments);
            assertEquals("-", labels[2].getText());
            assertEquals("-", labels[3].getText());
            return null;
        });
    }

    @Test
    void muestraLaCausaAlFallarBusquedaDeClientesYConsumidorFinal() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/clientes-electronicos", exchange -> {
            boolean consumidor = exchange.getRequestURI().getPath().endsWith("/consumidor-final");
            String body = consumidor ? "{\"success\":true,\"data\":null}"
                    : "{\"success\":false,\"message\":\"Sin permiso\",\"details\":[\"No tienes permiso de ventas\"]}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(consumidor ? 200 : 403, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            Object[] controls = fx(() -> {
                var app = new PosDesktopFxApplication();
                Field client = PosDesktopFxApplication.class.getDeclaredField("posApiClient");
                client.setAccessible(true);
                client.set(app, new PosApiClient("http://127.0.0.1:" + server.getAddress().getPort()));
                Field mode = PosDesktopFxApplication.class.getDeclaredField("electronicInvoicingEnabled");
                mode.setAccessible(true);
                ((javafx.beans.property.BooleanProperty) mode.get(app)).set(true);
                var customer = new TextField();
                var status = new Label();
                Method configure = PosDesktopFxApplication.class.getDeclaredMethod("configureElectronicCustomerAutocomplete",
                        TextField.class, Button.class, TextField.class, Label.class);
                configure.setAccessible(true);
                configure.invoke(app, customer, new Button(), new TextField(), status);
                customer.setText("EMPRESA");
                return new Object[] { customer, status };
            });
            Label status = (Label) controls[1];
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline && !fx(() -> status.getText().contains("permiso"))) Thread.sleep(30);
            assertTrue(fx(() -> status.getText().contains("No tienes permiso de ventas")));
            fx(() -> {
                var customer = (TextField) controls[0];
                customer.clear();
                customer.fireEvent(new javafx.event.ActionEvent());
                return null;
            });
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline && !fx(() -> status.getText().contains("Consumidor final válido"))) Thread.sleep(30);
            assertTrue(fx(() -> status.getText().contains("API no devolvió un Consumidor final válido")));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void desmarcarCancelaLaImpresionPendienteYNoLaReactivaAlMarcarDeNuevo() throws Exception {
        fx(() -> {
            CheckBox check = new CheckBox();
            check.setSelected(true);
            ElectronicPrintRequest pending = new ElectronicPrintRequest(check);
            assertTrue(pending.getAsBoolean());
            check.setSelected(false);
            assertFalse(pending.getAsBoolean());
            check.setSelected(true);
            assertFalse(pending.getAsBoolean());
            ElectronicPrintRequest next = new ElectronicPrintRequest(check);
            pending.close();
            assertTrue(check.isSelected());
            assertTrue(next.getAsBoolean());
            next.close();
            assertFalse(check.isSelected());
            ElectronicPrintRequest unchecked = new ElectronicPrintRequest(check);
            check.setSelected(true);
            assertFalse(unchecked.getAsBoolean());
            unchecked.close();
            assertTrue(check.isSelected());
            return null;
        });
    }

    @Test
    void nuevaVentaElectronicaEnfocaClienteYVentaNormalEnfocaValor() throws Exception {
        fx(() -> {
            PosDesktopFxApplication app = new PosDesktopFxApplication();
            Field mode = PosDesktopFxApplication.class.getDeclaredField("electronicInvoicingEnabled");
            mode.setAccessible(true);
            var enabled = (javafx.beans.property.BooleanProperty) mode.get(app);
            TextField customer = new TextField();
            TextField price = new TextField();
            Scene scene = new Scene(new VBox(customer, price));
            Method focus = PosDesktopFxApplication.class.getDeclaredMethod("focusNewSale", TextField.class, TextField.class);
            focus.setAccessible(true);
            enabled.set(true);
            price.requestFocus();
            focus.invoke(app, customer, price);
            assertSame(customer, scene.getFocusOwner());
            enabled.set(false);
            focus.invoke(app, customer, price);
            assertSame(price, scene.getFocusOwner());
            return null;
        });
    }

    @Test
    void mensajesElectronicosSoloSeMuestranConLaLuzEncendida() throws Exception {
        fx(() -> {
            PosDesktopFxApplication app = new PosDesktopFxApplication();
            Field mode = PosDesktopFxApplication.class.getDeclaredField("electronicInvoicingEnabled");
            mode.setAccessible(true);
            var enabled = (javafx.beans.property.BooleanProperty) mode.get(app);
            Label status = new Label();
            Method bind = PosDesktopFxApplication.class.getDeclaredMethod("bindSalesStatusVisibility", Label.class);
            bind.setAccessible(true);
            bind.invoke(app, status);
            Method electronic = PosDesktopFxApplication.class.getDeclaredMethod(
                    "setElectronicSalesStatus", Label.class, String.class, String.class);
            electronic.setAccessible(true);
            enabled.set(true);
            electronic.invoke(app, status, "No se pudo cargar Consumidor final.", "status-error");
            assertTrue(status.isVisible());
            enabled.set(false);
            assertFalse(status.isVisible());
            assertFalse(status.isManaged());
            // Una respuesta tardia tampoco debe aparecer en facturacion normal.
            electronic.invoke(app, status, "No se pudo enviar a Dataico.", "status-error");
            assertFalse(status.isVisible());
            enabled.set(true);
            assertTrue(status.isVisible());
            assertTrue(status.isManaged());
            enabled.set(false);
            Method normal = PosDesktopFxApplication.class.getDeclaredMethod("setSalesStatusInfo", Label.class, String.class);
            normal.setAccessible(true);
            normal.invoke(app, status, "Articulo agregado a la tabla.");
            assertTrue(status.isVisible());
            assertTrue(status.isManaged());
            assertFalse(status.getStyleClass().contains("status-error"));
            return null;
        });
    }

    @Test
    void ventaYBotonPdfUsanImpresionAutomaticaEnSegundoPlano() throws Exception {
        var llamadas = new java.util.concurrent.atomic.AtomicInteger();
        var liberar = new CountDownLatch(1);
        var segundaImpresion = new CountDownLatch(1);
        var app = fx(() -> new PosDesktopFxApplication() {
            @Override protected String printDataicoPdf(String url, String numero) throws Exception {
                assertFalse(Platform.isFxApplicationThread());
                assertEquals("https://example.test/factura.pdf", url);
                assertEquals("FEE123", numero);
                if (llamadas.incrementAndGet() == 2) {
                    segundaImpresion.countDown();
                    assertTrue(liberar.await(10, TimeUnit.SECONDS));
                }
                return "Térmica de prueba";
            }
        });
        Label estado = fx(() -> {
            Label label = new Label();
            Method imprimir = PosDesktopFxApplication.class.getDeclaredMethod("printDataicoReceipt", Label.class,
                    PosApiClient.ResultadoFacturaElectronicaResponse.class);
            imprimir.setAccessible(true);
            imprimir.invoke(app, label, new PosApiClient.ResultadoFacturaElectronicaResponse(
                    "uuid", "FEE123", "DIAN_ACEPTADO", null, null, null, "https://example.test/factura.pdf"));
            return label;
        });
        for (int i = 0; i < 100 && !fx(() -> estado.getText().contains("y a la impresora")); i++) Thread.sleep(50);
        assertTrue(fx(() -> estado.getText().contains("y a la impresora")));
        var stage = fx(() -> {
            Method crear = PosDesktopFxApplication.class.getDeclaredMethod("createElectronicInvoicesTable");
            crear.setAccessible(true);
            @SuppressWarnings("unchecked")
            var table = (javafx.scene.control.TableView<PosApiClient.FacturaElectronicaListadoResponse>) crear.invoke(app);
            table.getItems().add(new PosApiClient.FacturaElectronicaListadoResponse("id", null, "FEE", "FEE123", "Cliente", "123",
                    java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.TEN,
                    "DIAN_ACEPTADO", null, null, null, null, "https://example.test/factura.pdf", null));
            var window = new javafx.stage.Stage();
            window.setScene(new Scene(new VBox(table), 1150, 500));
            window.show();
            window.getScene().getRoot().applyCss();
            window.getScene().getRoot().layout();
            Button pdf = table.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(button -> "Imprimir PDF".equals(button.getAccessibleText())).findFirst().orElseThrow();
            assertFalse(pdf.isDisabled());
            pdf.fire();
            assertTrue(pdf.isDisabled());
            pdf.fire();
            return window;
        });
        try {
            assertTrue(segundaImpresion.await(5, TimeUnit.SECONDS));
            assertEquals(2, llamadas.get());
        } finally {
            liberar.countDown();
            fx(() -> { stage.hide(); return null; });
        }
    }

    @Test
    void facturaSinPdfInformaQueNoSeImprimio() throws Exception {
        fx(() -> {
            var app = new PosDesktopFxApplication() {
                @Override protected String printDataicoPdf(String url, String numero) {
                    throw new AssertionError("No debe imprimir sin PDF");
                }
            };
            Label label = new Label();
            Method imprimir = PosDesktopFxApplication.class.getDeclaredMethod("printDataicoReceipt", Label.class,
                    PosApiClient.ResultadoFacturaElectronicaResponse.class);
            imprimir.setAccessible(true);
            imprimir.invoke(app, label, new PosApiClient.ResultadoFacturaElectronicaResponse(
                    "uuid", "FEE123", null, null, null, null, null));
            assertTrue(label.getText().contains("No se imprimió"));
            return null;
        });
    }

    @Test
    void articuloSugierePorPrecioYTextoYConservaElPrecioDigitadoAlSeleccionar() throws Exception {
        AtomicReference<String> consulta = new AtomicReference<>();
        var fixture = fx(() -> new ArticulosFixture((texto, precio) -> {
            consulta.set(texto + ":" + precio.toPlainString());
            return java.util.List.of(new PosApiClient.SugerenciaArticuloResponse("1", "Café grande", new java.math.BigDecimal("5000")));
        }));
        try {
            esperarSugerencias(fixture, "Café grande");
            assertEquals(":3000", consulta.get());
            fx(() -> {
                snapshot(fixture.root, "article-autocomplete-table", 760, 440);
                guardarImagen(fixture.popup().getScene().getRoot().snapshot(null, null), "article-autocomplete-options");
                fixture.editor().setText("Caf");
                return null;
            });
            esperarSugerencias(fixture, "Café grande");
            assertEquals("CAF:3000", consulta.get());
            fx(() -> {
                fixture.tecla(KeyCode.DOWN);
                fixture.tecla(KeyCode.ENTER);
                assertEquals("CAFÉ GRANDE", fixture.table.getItems().getFirst().nombre());
                assertEquals(new java.math.BigDecimal("3000"), fixture.table.getItems().getFirst().precio());
                return null;
            });
        } finally { fx(() -> { fixture.stage.close(); return null; }); }
    }

    @Test
    void articuloConservaTextoLibreConSugerenciasYConfirmaAlSalirDelCampo() throws Exception {
        var fixture = fx(() -> new ArticulosFixture((texto, precio) -> java.util.List.of(
                new PosApiClient.SugerenciaArticuloResponse("1", "Café grande", java.math.BigDecimal.TEN))));
        try {
            esperarSugerencias(fixture, "Café grande");
            fx(() -> {
                fixture.editor().setText("café especial");
                assertEquals("CAFÉ ESPECIAL", fixture.editor().getText());
                fixture.editor().replaceText(5, 13, "niño");
                assertEquals("CAFÉ NIÑO", fixture.editor().getText());
                assertEquals(9, fixture.editor().getCaretPosition());
                fixture.editor().setText("Café especial");
                return null;
            });
            esperarSugerencias(fixture, "Café grande");
            fx(() -> {
                // Enter sin elegir con flechas no sustituye el nombre digitado.
                fixture.tecla(KeyCode.ENTER);
                assertEquals("CAFÉ ESPECIAL", fixture.table.getItems().getFirst().nombre());
                return null;
            });
            fx(() -> { fixture.editar(); return null; });
            esperarSugerencias(fixture, "Café grande");
            fx(() -> {
                fixture.editor().setText("Nombre antes de cobrar");
                fixture.otroCampo.requestFocus();
                assertEquals("NOMBRE ANTES DE COBRAR", fixture.table.getItems().getFirst().nombre());
                return null;
            });
        } finally { fx(() -> { fixture.stage.close(); return null; }); }
    }

    @Test
    void articuloPermiteEscrituraSiFallaBusquedaYEscapeCancelaSinGuardar() throws Exception {
        var fixture = fx(() -> new ArticulosFixture((texto, precio) -> { throw new IllegalStateException("Sin conexión"); }));
        try {
            esperarSugerencias(fixture, "Sugerencias no disponibles");
            fx(() -> {
                fixture.editor().setText("Nombre cancelado");
                fixture.tecla(KeyCode.ESCAPE);
                assertEquals("Artículo manual", fixture.table.getItems().getFirst().nombre());
                fixture.editar();
                return null;
            });
            esperarSugerencias(fixture, "Sugerencias no disponibles");
            fx(() -> {
                fixture.editor().setText("Nombre nuevo");
                fixture.tecla(KeyCode.ENTER);
                assertEquals("NOMBRE NUEVO", fixture.table.getItems().getFirst().nombre());
                return null;
            });
        } finally { fx(() -> { fixture.stage.close(); return null; }); }
    }

    @Test
    void articuloIgnoraRespuestaAntiguaDespuesDeEscribirOtroNombre() throws Exception {
        CountDownLatch primera = new CountDownLatch(1);
        CountDownLatch liberar = new CountDownLatch(1);
        var fixture = fx(() -> new ArticulosFixture((texto, precio) -> {
            if (texto.isEmpty()) {
                primera.countDown();
                try { assertTrue(liberar.await(10, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new RuntimeException(e); }
                return java.util.List.of(new PosApiClient.SugerenciaArticuloResponse("1", "Respuesta vieja", java.math.BigDecimal.TEN));
            }
            return java.util.List.of(new PosApiClient.SugerenciaArticuloResponse("2", "Respuesta nueva", java.math.BigDecimal.TEN));
        }));
        try {
            assertTrue(primera.await(5, TimeUnit.SECONDS));
            fx(() -> { fixture.editor().setText("nueva"); return null; });
            esperarSugerencias(fixture, "Respuesta nueva");
            liberar.countDown();
            // Dejar que llegue el resultado tardío antes de comprobar la selección visible.
            Thread.sleep(150);
            fx(() -> {
                assertTrue(fixture.textoPopup().contains("Respuesta nueva"));
                fixture.tecla(KeyCode.DOWN);
                fixture.tecla(KeyCode.ENTER);
                assertEquals("RESPUESTA NUEVA", fixture.table.getItems().getFirst().nombre());
                return null;
            });
        } finally {
            liberar.countDown();
            fx(() -> { fixture.stage.close(); return null; });
        }
    }

    private record ArticuloPrueba(String nombre, java.math.BigDecimal precio) { }

    private static final class ArticulosFixture {
        final javafx.stage.Stage stage = new javafx.stage.Stage();
        final javafx.scene.control.TableView<ArticuloPrueba> table = new javafx.scene.control.TableView<>();
        final javafx.scene.control.TableColumn<ArticuloPrueba, String> columna = new javafx.scene.control.TableColumn<>("Artículo");
        final TextField otroCampo = new TextField();
        final VBox root = new VBox(12);

        ArticulosFixture(java.util.function.BiFunction<String, java.math.BigDecimal,
                java.util.List<PosApiClient.SugerenciaArticuloResponse>> buscar) {
            table.setEditable(true);
            table.setColumnResizePolicy(javafx.scene.control.TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
            columna.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(cell.getValue().nombre()));
            columna.setCellFactory(column -> new com.posdesktop.pos.control.ArticuloAutocompleteCell<>(
                    ArticuloPrueba::precio, buscar, otroCampo::requestFocus));
            columna.setOnEditCommit(event -> table.getItems().set(event.getTablePosition().getRow(),
                    new ArticuloPrueba(event.getNewValue(), event.getRowValue().precio())));
            table.getColumns().add(columna);
            table.getItems().add(new ArticuloPrueba("Artículo manual", new java.math.BigDecimal("3000")));
            root.getChildren().addAll(new Label("Venta de prueba"), table, otroCampo);
            Scene scene = new Scene(root, 760, 440);
            scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());
            stage.setScene(scene);
            stage.show();
            editar();
        }

        void editar() {
            table.requestFocus();
            table.getSelectionModel().select(0);
            table.getFocusModel().focus(0, columna);
            table.applyCss();
            table.layout();
            table.edit(0, columna);
        }

        TextField editor() { return (TextField) table.lookup(".text-field"); }
        void tecla(KeyCode key) { Event.fireEvent(editor(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false)); }
        javafx.scene.control.ContextMenu popup() {
            return javafx.stage.Window.getWindows().stream().filter(javafx.scene.control.ContextMenu.class::isInstance)
                    .map(javafx.scene.control.ContextMenu.class::cast).filter(javafx.scene.control.ContextMenu::isShowing)
                    .findFirst().orElse(null);
        }
        String textoPopup() {
            var popup = popup();
            return popup == null ? "" : popup.getItems().stream().map(item ->
                    ((Label) ((javafx.scene.control.CustomMenuItem) item).getContent()).getText())
                    .collect(java.util.stream.Collectors.joining("\n"));
        }
    }

    private static void esperarSugerencias(ArticulosFixture fixture, String texto) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (fx(() -> fixture.textoPopup().contains(texto))) return;
            Thread.sleep(50);
        }
        fail("No se mostraron las sugerencias: " + texto);
    }

    @Test
    void configuracionDataicoCargaGuardaYExigeConfirmacionExplicita() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> body = new AtomicReference<>();
        server.createContext("/configuracion/dataico", exchange -> {
            boolean save = "PUT".equals(exchange.getRequestMethod());
            if (save) body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = ("""
                    {"success":true,"data":{"prefijo":"FEE","resolucion":"18760000001","siguienteNumero":%d,
                      "ambiente":"PRODUCCION","flexible":true,"version":%d,"accountId":"11111111-1111-4111-8111-111111111111",
                      "proveedorHabilitado":true,"tokenConfigurado":true,"baseUrl":"https://api.dataico.com/direct/dataico_api/v2",
                      "connectTimeoutSeconds":5,"readTimeoutSeconds":30}}
                    """).formatted(save ? 1789500105L : 1789500100L, save ? 1L : 0L).getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            VBox root = fx(() -> {
                PosDesktopFxApplication app = new PosDesktopFxApplication();
                Field client = PosDesktopFxApplication.class.getDeclaredField("posApiClient");
                client.setAccessible(true);
                client.set(app, new PosApiClient("http://127.0.0.1:" + server.getAddress().getPort()));
                Method screen = PosDesktopFxApplication.class.getDeclaredMethod("createDataicoSettingsScreen");
                screen.setAccessible(true);
                VBox view = (VBox) screen.invoke(app);
                Scene scene = new Scene(view, 1150, 760);
                scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());
                view.resize(1150, 760);
                view.applyCss();
                view.layout();
                return view;
            });
            esperarConfiguracion(root);
            fx(() -> {
                Button save = (Button) root.lookup("#dataico-save");
                CheckBox confirmation = (CheckBox) root.lookup("#dataico-confirmation");
                assertTrue(save.isDisabled());
                assertEquals("1789500100", ((TextField) root.lookup("#dataico-next-number")).getText());
                assertInstanceOf(PasswordField.class, root.lookup("#dataico-token"));
                assertEquals("", ((PasswordField) root.lookup("#dataico-token")).getText());
                assertEquals("11111111-1111-4111-8111-111111111111", ((TextField) root.lookup("#dataico-account-id")).getText());
                assertTrue(((CheckBox) root.lookup("#dataico-enabled")).isSelected());
                snapshot(root, "dataico-settings-wide", 1150, 760);
                snapshot(root, "dataico-settings-narrow", 760, 760);
                ((ToggleButton) root.lookup("#dataico-show-advanced")).fire();
                snapshot(root, "dataico-settings-advanced", 1150, 1000);
                ((ToggleButton) root.lookup("#dataico-show-advanced")).fire();
                confirmation.setSelected(true);
                assertFalse(save.isDisabled());
                ((TextField) root.lookup("#dataico-next-number")).setText("1789500105");
                assertFalse(confirmation.isSelected());
                assertTrue(save.isDisabled());
                ((PasswordField) root.lookup("#dataico-token")).setText("token_ficticio_de_prueba");
                ((TextField) root.lookup("#dataico-account-id")).setText("22222222-2222-4222-8222-222222222222");
                confirmation.setSelected(true);
                save.fire();
                assertTrue(save.isDisabled());
                return null;
            });
            esperarConfiguracion(root);
            fx(() -> {
                assertTrue(label(root, "#dataico-settings-status").getText().startsWith("Configuración guardada"));
                assertFalse(((CheckBox) root.lookup("#dataico-confirmation")).isSelected());
                assertEquals("", ((PasswordField) root.lookup("#dataico-token")).getText());
                return null;
            });
            assertNotNull(body.get());
            assertTrue(body.get().contains("\"siguienteNumeroActual\":1789500100"));
            assertTrue(body.get().contains("\"siguienteNumero\":1789500105"));
            assertTrue(body.get().contains("\"version\":0"));
            assertTrue(body.get().contains("\"token\":\"token_ficticio_de_prueba\""));
            assertTrue(body.get().contains("\"accountId\":\"22222222-2222-4222-8222-222222222222\""));
            assertTrue(body.get().contains("\"proveedorHabilitado\":true"));
            assertTrue(body.get().contains("\"connectTimeoutSeconds\":5"));
            assertTrue(body.get().contains("\"readTimeoutSeconds\":30"));
        } finally {
            server.stop(0);
        }
    }

    private static void esperarConfiguracion(VBox root) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (fx(() -> !root.lookup("#dataico-reload").isDisabled())) return;
            Thread.sleep(50);
        }
        fail("La configuración no terminó a tiempo");
    }

    @Test
    void configuracionSoloEsAccesibleConLuzEncendidaYCierraAlApagarla() throws Exception {
        fx(() -> {
            PosDesktopFxApplication app = new PosDesktopFxApplication();
            Field sessionField = PosDesktopFxApplication.class.getDeclaredField("authenticatedSession");
            sessionField.setAccessible(true);
            sessionField.set(app, new PosApiClient.AuthSessionResponse(null, null, null, "admin-prueba", "Prueba",
                    java.util.List.of("ADMIN"), java.util.List.of("VENTAS_VIEW")));
            Method configure = PosDesktopFxApplication.class.getDeclaredMethod("configureAuthorizedScreens");
            configure.setAccessible(true);
            configure.invoke(app);
            Field factoriesField = PosDesktopFxApplication.class.getDeclaredField("screenFactories");
            factoriesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            var factories = (java.util.Map<String, java.util.function.Supplier<Node>>) factoriesField.get(app);
            var aperturas = new java.util.concurrent.atomic.AtomicInteger();
            factories.put("Configuración Dataico", () -> {
                aperturas.incrementAndGet();
                VBox settings = new VBox();
                settings.setId("settings-prueba");
                return settings;
            });
            VBox ventas = new VBox();
            ventas.setId("ventas-prueba");
            Field cachedSales = PosDesktopFxApplication.class.getDeclaredField("cachedSalesScreen");
            cachedSales.setAccessible(true);
            cachedSales.set(app, ventas);
            Field hostField = PosDesktopFxApplication.class.getDeclaredField("contentHost");
            hostField.setAccessible(true);
            var host = (javafx.scene.layout.StackPane) hostField.get(app);
            Method sidebarMethod = PosDesktopFxApplication.class.getDeclaredMethod("createSidebar");
            sidebarMethod.setAccessible(true);
            VBox sidebar = (VBox) sidebarMethod.invoke(app);
            VBox root = new VBox(sidebar, host);
            new Scene(root, 1200, 800);
            root.applyCss();
            root.layout();
            ToggleButton light = (ToggleButton) sidebar.lookup(".electronic-invoice-toggle");
            ToggleButton settings = sidebar.lookupAll(".nav-button").stream()
                    .filter(node -> node instanceof ToggleButton button && "Configuración Dataico".equals(button.getText()))
                    .map(node -> (ToggleButton) node).findFirst().orElseThrow();
            assertFalse(settings.isVisible());
            assertFalse(settings.isManaged());
            Method show = PosDesktopFxApplication.class.getDeclaredMethod("showScreen", String.class);
            show.setAccessible(true);
            show.invoke(app, "Configuración Dataico");
            assertEquals(0, aperturas.get(), "Ni siquiera debe crear la configuración con la luz apagada");
            assertSame(ventas, host.getChildren().getFirst());

            light.fire();
            assertTrue(settings.isVisible());
            assertTrue(settings.isManaged());
            settings.fire();
            root.applyCss();
            root.layout();
            assertEquals(1, aperturas.get());
            assertNotNull(host.lookup("#settings-prueba"));
            light.fire();
            assertFalse(settings.isVisible());
            assertFalse(settings.isManaged());
            assertNull(host.lookup("#settings-prueba"));
            assertSame(ventas, host.getChildren().getFirst());
            assertEquals("Ventas", ((ToggleButton) settings.getToggleGroup().getSelectedToggle()).getText());

            // La restricción al rol ADMIN se mantiene incluso en modo electrónico.
            sessionField.set(app, new PosApiClient.AuthSessionResponse(null, null, null, "vendedor-prueba", "Prueba",
                    java.util.List.of("VENDEDOR"), java.util.List.of("VENTAS_VIEW")));
            configure.invoke(app);
            assertFalse(factories.containsKey("Configuración Dataico"));
            return null;
        });
    }

    @Test
    void barraGlobalFuncionaDesdeControlesNoEditablesEscenaYDialogos() throws Exception {
        fx(() -> {
            PosDesktopFxApplication app = new PosDesktopFxApplication();
            Button button = new Button("Botón de prueba");
            Label label = new Label("Área no editable");
            CheckBox check = new CheckBox("Check de prueba");
            var table = new javafx.scene.control.TableView<String>();
            TextField text = new TextField();
            VBox root = new VBox(button, label, check, table, text);
            Scene scene = new Scene(root, 800, 600);
            configurarAtajoGlobal(app, scene);
            Field modeField = PosDesktopFxApplication.class.getDeclaredField("electronicInvoicingEnabled");
            modeField.setAccessible(true);
            var mode = (javafx.beans.property.BooleanProperty) modeField.get(app);
            boolean expected = false;
            for (javafx.event.EventTarget target : java.util.List.of(button, label, check, table, text, root, scene)) {
                Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_TYPED, "/", "/", KeyCode.UNDEFINED, false, false, false, false));
                expected = !expected;
                assertEquals(expected, mode.get(), "Debe alternar exactamente una vez desde cualquier control");
            }
            assertEquals("", text.getText());
            assertFalse(check.isSelected());
            // Los modificadores de otros atajos no deben activar esta acción.
            Event.fireEvent(button, new KeyEvent(KeyEvent.KEY_TYPED, "/", "/", KeyCode.UNDEFINED, false, true, false, false));
            assertEquals(expected, mode.get());

            // El mismo manejador queda instalado en los diálogos, aunque no sean textboxes.
            javafx.stage.Stage dialog = new javafx.stage.Stage();
            Method popup = PosDesktopFxApplication.class.getDeclaredMethod("configurePopupEscapeClose", javafx.stage.Stage.class);
            popup.setAccessible(true);
            popup.invoke(app, dialog);
            Label dialogLabel = new Label("Diálogo de prueba");
            dialog.setScene(new Scene(new VBox(dialogLabel)));
            Event.fireEvent(dialogLabel, new KeyEvent(KeyEvent.KEY_TYPED, "/", "/", KeyCode.UNDEFINED, false, false, false, false));
            expected = !expected;
            assertEquals(expected, mode.get());
            dialog.close();

            Field session = PosDesktopFxApplication.class.getDeclaredField("authenticatedSession");
            session.setAccessible(true);
            session.set(app, null);
            Event.fireEvent(root, new KeyEvent(KeyEvent.KEY_TYPED, "/", "/", KeyCode.UNDEFINED, false, false, false, false));
            assertEquals(expected, mode.get(), "No debe cambiar el modo antes de iniciar sesión");
            session.set(app, new PosApiClient.AuthSessionResponse(null, null, null, "prueba", "Prueba",
                    java.util.List.of("ADMIN"), java.util.List.of("VENTAS_VIEW")));
            Field available = PosDesktopFxApplication.class.getDeclaredField("apiAvailable");
            available.setAccessible(true);
            ((javafx.beans.property.BooleanProperty) available.get(app)).set(false);
            Event.fireEvent(root, new KeyEvent(KeyEvent.KEY_TYPED, "/", "/", KeyCode.UNDEFINED, false, false, false, false));
            assertEquals(expected, mode.get(), "Debe respetar el bloqueo de disponibilidad de la API");
            return null;
        });
    }

    private static void configurarAtajoGlobal(PosDesktopFxApplication app, Scene scene) throws Exception {
        Field session = PosDesktopFxApplication.class.getDeclaredField("authenticatedSession");
        session.setAccessible(true);
        session.set(app, new PosApiClient.AuthSessionResponse(null, null, null, "prueba", "Prueba",
                java.util.List.of("ADMIN"), java.util.List.of("VENTAS_VIEW")));
        Field available = PosDesktopFxApplication.class.getDeclaredField("apiAvailable");
        available.setAccessible(true);
        ((javafx.beans.property.BooleanProperty) available.get(app)).set(true);
        Method shortcut = PosDesktopFxApplication.class.getDeclaredMethod("configureGlobalShortcuts", Scene.class);
        shortcut.setAccessible(true);
        shortcut.invoke(app, scene);
    }

    @Test
    void barraAlternaFacturacionSinEscribirElCaracterYActualizaElMenu() throws Exception {
        fx(() -> {
            PosDesktopFxApplication app = new PosDesktopFxApplication();
            Field factoriesField = PosDesktopFxApplication.class.getDeclaredField("screenFactories");
            factoriesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            var factories = (java.util.Map<String, java.util.function.Supplier<Node>>) factoriesField.get(app);
            for (String key : java.util.List.of("Ventas", "Cierre", "Separados", "Movimientos")) {
                factories.put(key, VBox::new);
            }
            Method sidebarMethod = PosDesktopFxApplication.class.getDeclaredMethod("createSidebar");
            sidebarMethod.setAccessible(true);
            VBox sidebar = (VBox) sidebarMethod.invoke(app);
            Method screen = PosDesktopFxApplication.class.getDeclaredMethod("createSalesScreen");
            screen.setAccessible(true);
            VBox sales = (VBox) screen.invoke(app);
            VBox root = new VBox(sidebar, sales);
            Scene scene = new Scene(root, 1200, 800);
            configurarAtajoGlobal(app, scene);
            root.applyCss();
            root.layout();
            ToggleButton light = (ToggleButton) sidebar.lookup(".electronic-invoice-toggle");
            TextField price = sales.lookupAll(".text-field").stream().filter(node -> node instanceof TextField field
                    && "Valor unitario".equals(field.getPromptText())).map(node -> (TextField) node).findFirst().orElseThrow();
            assertFalse(light.isSelected());
            Event.fireEvent(price, new KeyEvent(KeyEvent.KEY_TYPED, "/", "/", KeyCode.UNDEFINED, false, false, false, false));
            assertTrue(light.isSelected());
            assertEquals("", price.getText());
            for (Node node : sidebar.lookupAll(".nav-button")) {
                if (node instanceof ToggleButton button && !"Ventas".equals(button.getText())) {
                    assertFalse(button.isVisible());
                    assertFalse(button.isManaged());
                }
            }
            // También funciona cuando la distribución del teclado necesita Shift para escribir /.
            Event.fireEvent(price, new KeyEvent(KeyEvent.KEY_TYPED, "/", "/", KeyCode.UNDEFINED, true, false, false, false));
            assertFalse(light.isSelected());
            assertEquals("", price.getText());
            for (Node node : sidebar.lookupAll(".nav-button")) {
                assertTrue(node.isVisible());
                assertTrue(node.isManaged());
            }
            return null;
        });
    }

    @Test
    void compactaFiltrosYCalculaTotalDelPeriodoConsultadoConEstadosDeCargaVacioYError() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> respuesta = new AtomicReference<>("""
                {"success":true,"data":[
                  {"id":"1","numeroFactura":"FEE1","fechaEmision":"2026-10-16T14:53:00","clienteIdentificacion":"222222222222","clienteNombre":"CONSUMIDOR FINAL","total":6000},
                  {"id":"2","numeroFactura":"FEE2","fechaEmision":"2026-10-16T14:23:00","clienteIdentificacion":"222222222222","clienteNombre":"CONSUMIDOR FINAL","total":3000},
                  {"id":"3","numeroFactura":"FEE3","fechaEmision":"2026-10-16T14:21:00","clienteIdentificacion":"123456789","clienteNombre":"Cliente de prueba","total":3000},
                  {"id":"4","numeroFactura":"FEE4","fechaEmision":"2026-10-16T13:28:00","clienteIdentificacion":"987654321","clienteNombre":"Cliente de prueba","total":3000}
                ]}
                """);
        AtomicReference<String> query = new AtomicReference<>();
        server.createContext("/ventas/facturas-electronicas", exchange -> {
            query.set(exchange.getRequestURI().getRawQuery());
            String json = respuesta.get();
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(json.contains("false") ? 500 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            VBox root = fx(() -> {
                PosDesktopFxApplication app = new PosDesktopFxApplication();
                Field client = PosDesktopFxApplication.class.getDeclaredField("posApiClient");
                client.setAccessible(true);
                client.set(app, new PosApiClient("http://127.0.0.1:" + server.getAddress().getPort()));
                Method screen = PosDesktopFxApplication.class.getDeclaredMethod("createElectronicInvoicesScreen");
                screen.setAccessible(true);
                VBox view = (VBox) screen.invoke(app);
                Scene scene = new Scene(view, 1150, 690);
                scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());
                view.resize(1150, 690);
                view.applyCss();
                view.layout();
                return view;
            });
            esperarConsulta(root);
            fx(() -> {
                assertTrue(label(root, ".electronic-invoice-total-amount").getText().contains("15.000"));
                String fecha = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
                assertEquals("Total facturado del " + fecha + " al " + fecha,
                        label(root, ".electronic-invoice-total-period").getText());
                VBox filtros = (VBox) root.lookup(".electronic-invoice-filters");
                FlowPane estados = (FlowPane) filtros.getChildren().get(2);
                assertFalse(estados.isVisible());
                assertFalse(estados.isManaged());
                assertTrue(filtros.getHeight() < 190, "El filtro habitual debe ocupar menos de 190 px");
                snapshot(root, "electronic-invoices-wide", 1150, 690);
                ToggleButton desplegar = (ToggleButton) root.lookup(".electronic-invoice-filters .toggle-button");
                desplegar.fire();
                assertTrue(estados.isVisible());
                assertTrue(estados.isManaged());
                snapshot(root, "electronic-invoices-states", 1150, 690);
                desplegar.fire();
                snapshot(root, "electronic-invoices-narrow", 760, 690);
                for (var row : filtros.getChildren()) {
                    if (row instanceof FlowPane pane && pane.isManaged()) {
                        for (var child : pane.getChildren()) {
                            assertTrue(child.getBoundsInParent().getMaxX() <= pane.getWidth() + 1,
                                    "Los controles deben envolverse sin desbordar la fila");
                        }
                    }
                }
                // Capturar la consulta antes de que el usuario vuelva a editar los controles.
                FlowPane periodo = (FlowPane) filtros.getChildren().get(0);
                DatePicker inicio = (DatePicker) ((VBox) periodo.getChildren().get(0)).getChildren().get(1);
                inicio.setValue(LocalDate.now().minusDays(2));
                boton(root).fire();
                assertEquals("—", label(root, ".electronic-invoice-total-amount").getText());
                inicio.setValue(LocalDate.now().minusYears(1));
                return null;
            });
            esperarConsulta(root);
            assertTrue(query.get().contains(LocalDate.now().minusDays(2).toString()));
            fx(() -> {
                assertFalse(label(root, ".electronic-invoice-total-period").getText()
                        .contains(LocalDate.now().minusYears(1).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))));
                return null;
            });
            respuesta.set("{\"success\":true,\"data\":[]}");
            fx(() -> { boton(root).fire(); return null; });
            esperarConsulta(root);
            fx(() -> {
                assertTrue(label(root, ".electronic-invoice-total-amount").getText().endsWith("0"));
                assertEquals("0 facturas encontradas", label(root, ".electronic-invoice-summary").getText());
                return null;
            });
            respuesta.set("{\"success\":false,\"message\":\"Error de prueba\"}");
            fx(() -> { boton(root).fire(); return null; });
            esperarConsulta(root);
            fx(() -> {
                assertEquals("—", label(root, ".electronic-invoice-total-amount").getText());
                assertTrue(label(root, ".electronic-invoice-summary").getText().contains("No se pudieron"));
                return null;
            });
            respuesta.set("{\"success\":true,\"data\":[]}");
            fx(() -> {
                root.lookupAll(".electronic-invoice-quick-filter").stream()
                        .map(node -> (Button) node).filter(button -> "Día".equals(button.getText()))
                        .findFirst().orElseThrow().fire();
                return null;
            });
            esperarConsulta(root);
            assertTrue(query.get().contains("fechaInicial=" + LocalDate.now()));
            assertTrue(query.get().contains("fechaFinal=" + LocalDate.now()));
        } finally {
            server.stop(0);
        }
    }

    private static Label label(VBox root, String selector) { return (Label) root.lookup(selector); }
    private static Button boton(VBox root) { return (Button) root.lookup(".electronic-invoice-filter-action"); }

    private static void esperarConsulta(VBox root) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (fx(() -> !boton(root).isDisabled())) return;
            Thread.sleep(50);
        }
        fail("La consulta no terminó a tiempo");
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    private static void snapshot(VBox view, String name, double width, double height) throws Exception {
        view.resize(width, height);
        view.applyCss();
        view.layout();
        WritableImage image = view.snapshot(null, null);
        guardarImagen(image, name);
    }

    private static void guardarImagen(WritableImage image, String name) throws Exception {
        BufferedImage png = new BufferedImage((int) image.getWidth(), (int) image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < png.getHeight(); y++) {
            for (int x = 0; x < png.getWidth(); x++) png.setRGB(x, y, image.getPixelReader().getArgb(x, y));
        }
        Path output = Path.of("target", "ui-review", name + ".png");
        Files.createDirectories(output.getParent());
        ImageIO.write(png, "png", output.toFile());
    }
}
