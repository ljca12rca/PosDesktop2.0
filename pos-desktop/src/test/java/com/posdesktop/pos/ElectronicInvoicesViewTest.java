package com.posdesktop.pos;

import static org.junit.jupiter.api.Assertions.*;

import com.posdesktop.pos.integration.PosApiClient;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.IOException;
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
import java.util.List;
import java.math.BigDecimal;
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
    @Test void cashierTaxEditorIsKeyboardAccessibleAndTableOnlyShowsTaxControlsInElectronicMode()throws Exception{
        fx(()->{
            var app=new PosDesktopFxApplication();Field mode=PosDesktopFxApplication.class.getDeclaredField("electronicInvoicingEnabled");mode.setAccessible(true);var enabled=(javafx.beans.property.BooleanProperty)mode.get(app);
            TextField price=new TextField();Method factory=PosDesktopFxApplication.class.getDeclaredMethod("createSalesDraftTable",TextField.class);factory.setAccessible(true);
            var table=(javafx.scene.control.TableView<?>)factory.invoke(app,price);var taxColumn=table.getColumns().stream().filter(c->c.getText().contains("F4")).findFirst().orElseThrow();assertFalse(taxColumn.isVisible());enabled.set(true);assertTrue(taxColumn.isVisible());
            var root=new VBox(12,price,table);var stage=new javafx.stage.Stage();var scene=new Scene(root,760,500);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());stage.setScene(scene);stage.show();
            var automationError=new AtomicReference<Throwable>();
            Platform.runLater(()->{try{
                var window=javafx.stage.Window.getWindows().stream().filter(w->w!=stage&&w.getScene()!=null&&w.getScene().getRoot().lookup("#sale-tax-dialog")!=null).findFirst().orElseThrow();
                var pane=(javafx.scene.control.DialogPane)window.getScene().getRoot().lookup("#sale-tax-dialog");
                var treatment=(javafx.scene.control.ComboBox<?>)pane.lookup("#sale-tax-treatment");treatment.getSelectionModel().select(1);
                snapshot(pane,"cashier-tax-editor",520,540);
                var save=pane.getButtonTypes().stream().filter(b->b.getButtonData()==javafx.scene.control.ButtonBar.ButtonData.OK_DONE).findFirst().orElseThrow();((Button)pane.lookupButton(save)).fire();
            }catch(Throwable error){automationError.set(error);javafx.stage.Window.getWindows().stream().filter(w->w!=stage).toList().forEach(javafx.stage.Window::hide);}});
            try{var result=com.posdesktop.pos.fiscal.SaleTaxEditor.show(stage,List.of());if(automationError.get()!=null)throw new AssertionError(automationError.get());assertTrue(result.isPresent());assertEquals(new BigDecimal("19"),result.get().getFirst().percent());}
            finally{stage.close();}return null;
        });
    }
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
    @Test
    void configuracionFiscalSeparaAmbientesLimpiaSecretosYNoDesborda() throws Exception {
        AtomicReference<String> savedProvider=new AtomicReference<>();
        AtomicReference<Boolean> fail=new AtomicReference<>(false);
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/facturacion/",exchange->{String path=exchange.getRequestURI().getPath();String body;
            if(path.equals("/facturacion/proveedor")) {
                if("PUT".equals(exchange.getRequestMethod()))savedProvider.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
                body="{\"success\":true,\"data\":{\"provider\":\"DATAICO\",\"version\":0,\"directEmissionEnabled\":false}}";
            } else {
                String env=path.endsWith("PRODUCCION")?"PRODUCCION":"PRUEBAS";
                body="{\"success\":true,\"data\":{\"environment\":\""+env+"\",\"version\":0,\"configuration\":null,\"technicalKeyConfigured\":false,\"softwarePinConfigured\":false,\"certificateConfigured\":false}}";
            }
            if(fail.get())body="{\"success\":false,\"message\":\"Error de prueba\"}";
            try(exchange){byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(fail.get()?500:200,bytes.length);exchange.getResponseBody().write(bytes);}
        });server.start();
        try {
            VBox root=fx(()->{
                var pane=new com.posdesktop.pos.fiscal.FiscalSettingsPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort()));
                VBox view=new VBox(pane);Scene scene=new Scene(view,1150,800);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());view.resize(1150,800);view.applyCss();view.layout();return view;
            });
            waitUntil(()->!((Button)root.lookup("#dian-settings-save")).isDisabled()&&!((Button)root.lookup("#fiscal-provider-save")).isDisabled());
            fx(()->{
                ((TextField)root.lookup("#dian-nit")).setText("860324218");((PasswordField)root.lookup("#dian-software-pin")).setText("PIN-LOCAL-PRUEBA");
                ((javafx.scene.control.ComboBox<?>)root.lookup("#fiscal-provider")).getSelectionModel().selectLast();((Button)root.lookup("#fiscal-provider-save")).fire();
                snapshot(root,"fiscal-settings-wide",1150,1800);snapshot(root,"fiscal-settings-narrow",740,2400);
                for(Node node:root.lookupAll(".fiscal-flow")) {FlowPane row=(FlowPane)node;for(Node child:row.getChildren())assertTrue(child.getBoundsInParent().getMaxX()<=row.getWidth()+1,"Los campos fiscales deben envolver a la siguiente fila.");}
                return null;
            });
            waitUntil(()->savedProvider.get()!=null);assertTrue(savedProvider.get().contains("DIAN_DIRECT"));
            fx(()->{((javafx.scene.control.ComboBox<?>)root.lookup("#dian-settings-environment")).getSelectionModel().selectLast();return null;});
            waitUntil(()->((Label)root.lookup("#dian-settings-status")).getText().contains("PRODUCCION cargada"));
            fx(()->{assertEquals("",((TextField)root.lookup("#dian-nit")).getText());assertEquals("",((PasswordField)root.lookup("#dian-software-pin")).getText());return null;});
            fail.set(true);fx(()->{((Button)root.lookup("#dian-settings-reload")).fire();return null;});
            waitUntil(()->((Label)root.lookup("#dian-settings-status")).getText().contains("No se pudo confirmar"));
            assertTrue(fx(()->((Button)root.lookup("#dian-settings-save")).isDisabled()));
        } finally {server.stop(0);}
    }

    @Test
    void configuracionDianMuestraElGuardadoConservaLosDatosYRecargaElAmbiente() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        var address = new PosApiClient.DianAddress("Calle de prueba", "05001", "Medellín", "05", "Antioquia", "CO");
        var issuer = new PosApiClient.DianParty("31", "860324218", "1", "Emisor de prueba",
                "R-99-PN", "01", "IVA", address);
        var numbering = new PosApiClient.DianNumbering("TEST", "123456", LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31), 1, 100);
        var config = new PosApiClient.DianConfiguration("POS", java.util.UUID.randomUUID().toString(), null,
                "860324218", "1", issuer, "1", numbering, 1);
        var saved = new AtomicReference<>(new PosApiClient.DianSettingsResponse("PRODUCCION", 1, config,
                true, true, true));
        var rejected = new java.util.concurrent.atomic.AtomicBoolean(true);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/facturacion/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            Object data = java.util.Map.of();
            int httpStatus = 200;
            if (path.equals("/facturacion/dian/configuracion/PRODUCCION")) {
                if ("PUT".equals(exchange.getRequestMethod())) {
                    var request = mapper.readValue(exchange.getRequestBody(), PosApiClient.SaveDianSettings.class);
                    if (rejected.get()) {
                        httpStatus = 400;
                    } else {
                        saved.set(new PosApiClient.DianSettingsResponse("PRODUCCION", 2, request.configuration(),
                                true, true, true));
                    }
                }
                data = saved.get();
            } else if (path.equals("/facturacion/proveedor")) {
                data = new PosApiClient.FiscalProviderResponse("DATAICO", 0, false);
            } else if (path.equals("/facturacion/flujo/configuracion")) {
                data = new PosApiClient.WorkflowSettings(new PosApiClient.WorkflowConfiguration(
                        false, "PRUEBAS", "MM80", false), 0);
            } else {
                httpStatus = 404;
            }
            var response = httpStatus == 200 ? java.util.Map.of("success", true, "data", data)
                    : java.util.Map.of("success", false, "message", "El servidor rechazó el guardado");
            try (exchange) {
                var bytes = mapper.writeValueAsBytes(response);
                exchange.sendResponseHeaders(httpStatus, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var api = new PosApiClient("http://127.0.0.1:" + server.getAddress().getPort());
            var environment = new AtomicReference<>("PRODUCCION");
            Callable<VBox> open = () -> new com.posdesktop.pos.fiscal.FiscalSettingsPane(
                    api, environment.get(), environment::set);
            VBox form = fx(open);
            waitUntil(() -> !((Button)form.lookup("#dian-settings-save")).isDisabled());
            fx(() -> {
                ((TextField)form.lookup("#dian-name")).setText("Emisor corregido");
                ((PasswordField)form.lookup("#dian-software-pin")).setText("PIN-TEST");
                ((Button)form.lookup("#dian-settings-save")).fire();
                return null;
            });
            waitUntil(() -> label(form, "#dian-settings-save-status").getText().contains("rechazó"));
            rejected.set(false);
            fx(() -> {
                assertEquals("Emisor corregido", ((TextField)form.lookup("#dian-name")).getText());
                assertEquals("PIN-TEST", ((PasswordField)form.lookup("#dian-software-pin")).getText());
                ((Button)form.lookup("#dian-settings-save")).fire();
                return null;
            });
            waitUntil(() -> label(form, "#dian-settings-save-status").getText().contains("PRODUCCION guardada"));
            VBox reopened = fx(open);
            waitUntil(() -> !((Button)reopened.lookup("#dian-settings-save")).isDisabled());
            fx(() -> {
                assertEquals("Emisor corregido", ((TextField)reopened.lookup("#dian-name")).getText());
                assertEquals("", ((PasswordField)reopened.lookup("#dian-software-pin")).getText());
                assertEquals("05001", saved.get().configuration().issuer().address().cityCode());
                return null;
            });
        } finally {
            server.stop(0);
        }
    }

    @Test
    void documentosFiscalesDistinguenBorradorDeIntentoYRespetanPermisoDeEdicion() throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/facturacion/documentos",exchange->{String body="""
            {"success":true,"data":[
              {"id":"1","saleId":"s1","customerId":"c1","provider":"DATAICO","purpose":"ENVIO","environment":"PRUEBAS","number":"TEST1","customer":"Cliente de prueba","total":100,"state":"INCIERTO","createdAt":"2026-10-30T10:00:00"},
              {"id":"2","saleId":"s2","customerId":"c2","provider":"DIAN_DIRECT","purpose":"BORRADOR","environment":"PRUEBAS","number":"TEST2","customer":"Cliente de prueba","total":100,"state":"BORRADOR_SIN_FIRMA","createdAt":"2026-10-30T10:00:00"}
            ]}
            """;try(exchange){byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);}});server.start();
        try {
            VBox root=fx(()->{var pane=new com.posdesktop.pos.fiscal.FiscalDocumentsPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort()),true);VBox view=new VBox(pane);Scene scene=new Scene(view,1150,740);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());return view;});
            waitUntil(()->!((Button)root.lookup("#fiscal-documents-reload")).isDisabled());
            fx(()->{
                var table=(javafx.scene.control.TableView<?>)root.lookup("#fiscal-documents-table");assertEquals(2,table.getItems().size());
                table.getSelectionModel().selectFirst();assertFalse(((Button)root.lookup("#fiscal-attempt-consult")).isDisabled());assertTrue(((Button)root.lookup("#fiscal-attempt-retry")).isDisabled());
                table.getSelectionModel().selectLast();assertTrue(((Button)root.lookup("#fiscal-attempt-consult")).isDisabled());assertTrue(((Button)root.lookup("#fiscal-attempt-retry")).isDisabled());
                snapshot(root,"fiscal-documents-wide",1150,740);return null;
            });
        }finally{server.stop(0);}
    }
    @Test
    void evidenciaPermiteFirmaDePruebaYVerificacionSinEnviarFactura()throws Exception {
        var signed=new java.util.concurrent.atomic.AtomicBoolean();var verified=new java.util.concurrent.atomic.AtomicBoolean();
        var releaseSignature = new CountDownLatch(1);
        var unexpected=new java.util.concurrent.atomic.AtomicInteger();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        String summary="\"id\":\"local-1\",\"saleId\":\"sale\",\"customerId\":\"customer\",\"provider\":\"DIAN_DIRECT\",\"purpose\":\"BORRADOR\",\"environment\":\"PRUEBAS\",\"number\":\"PRUEBA1\",\"customer\":\"Cliente de prueba\",\"total\":100,\"createdAt\":\"2026-10-30T10:00:00\"";
        server.createContext("/",exchange->{String path=exchange.getRequestURI().getPath(),body;
            String s="{"+summary+",\"state\":\""+(signed.get()?"FIRMADO_LOCAL":"BORRADOR_SIN_FIRMA")+"\"}";
            if(path.equals("/facturacion/documentos"))body="{\"success\":true,\"data\":["+s+"]}";
            else if(path.equals("/facturacion/documentos/local-1"))body="{\"success\":true,\"data\":{\"summary\":"+s+",\"format\":\""+(signed.get()?"DIAN_SIGNED_LOCAL_V1":"DIAN_INVOICE_V1")+"\",\"snapshot\":\"{}\",\"xml\":\"<Invoice/>\",\"hash\":\"huella-local\",\"events\":[]}}";
            else if(path.equals("/facturacion/documentos/local-1/firma-local")&&"POST".equals(exchange.getRequestMethod())){
                signed.set(true);
                try {
                    if (!releaseSignature.await(10, TimeUnit.SECONDS)) throw new IOException("No se liberó la respuesta de firma de prueba.");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                body="{\"success\":true,\"data\":{\"id\":\"local-1\",\"number\":\"PRUEBA1\",\"state\":\"FIRMADO_LOCAL\",\"signatureValid\":true,\"trustVerified\":false,\"readyToTransmit\":false}}";
            }
            else if(path.endsWith("/firma-local/validacion")){verified.set(true);body="{\"success\":true,\"data\":{\"valid\":true,\"trustVerified\":false,\"readyToTransmit\":false,\"issues\":[]}}";}
            else{unexpected.incrementAndGet();body="{\"success\":false}";}
            try(exchange){byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);}
        });server.start();
        try {
            VBox root=fx(()->{VBox view=new VBox(new com.posdesktop.pos.fiscal.FiscalDocumentsPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort()),true));new Scene(view,1150,740);return view;});
            waitUntil(()->!((Button)root.lookup("#fiscal-documents-reload")).isDisabled());
            fx(()->{((javafx.scene.control.TableView<?>)root.lookup("#fiscal-documents-table")).getSelectionModel().selectFirst();((Button)root.lookup("#fiscal-document-view")).fire();return null;});
            waitUntil(()->javafx.stage.Window.getWindows().stream().anyMatch(w->w.getScene().lookup("#fiscal-sign-local")!=null));
            fx(()->{var window=javafx.stage.Window.getWindows().stream().filter(w->w.getScene().lookup("#fiscal-sign-local")!=null).findFirst().orElseThrow();
                Button sign=(Button)window.getScene().lookup("#fiscal-sign-local");assertTrue(sign.isVisible());assertFalse(window.getScene().lookup("#fiscal-verify-local").isVisible());
                snapshot((VBox)((javafx.scene.control.ScrollPane)window.getScene().getRoot()).getContent(),"fiscal-evidence-sign",900,680);sign.fire();return null;});
            // El servidor ya firmó, pero su respuesta aún no ha actualizado la interfaz.
            waitUntil(signed::get);
            fx(() -> {
                var table = (javafx.scene.control.TableView<?>) root.lookup("#fiscal-documents-table");
                var document = (PosApiClient.FiscalDocumentSummary) table.getItems().getFirst();
                assertEquals("BORRADOR_SIN_FIRMA", document.state());
                assertFalse(((Button) root.lookup("#fiscal-documents-reload")).isDisabled());
                return null;
            });
            releaseSignature.countDown();
            // Esperar el resultado visible de la recarga, no solo la bandera del servidor.
            waitUntil(() -> {
                var table = (javafx.scene.control.TableView<?>) root.lookup("#fiscal-documents-table");
                return !((Button) root.lookup("#fiscal-documents-reload")).isDisabled()
                        && table.getItems().size() == 1
                        && "FIRMADO_LOCAL".equals(((PosApiClient.FiscalDocumentSummary) table.getItems().getFirst()).state());
            });
            fx(()->{javafx.stage.Window.getWindows().stream().filter(w->w instanceof javafx.stage.Stage).toList().forEach(w->((javafx.stage.Stage)w).close());
                ((javafx.scene.control.TableView<?>)root.lookup("#fiscal-documents-table")).getSelectionModel().selectFirst();((Button)root.lookup("#fiscal-document-view")).fire();return null;});
            waitUntil(()->javafx.stage.Window.getWindows().stream().anyMatch(w->{var v=w.getScene().lookup("#fiscal-verify-local");return v!=null&&v.isVisible();}));
            fx(()->{var window=javafx.stage.Window.getWindows().stream().filter(w->w.getScene().lookup("#fiscal-verify-local")!=null).findFirst().orElseThrow();assertFalse(window.getScene().lookup("#fiscal-sign-local").isVisible());((Button)window.getScene().lookup("#fiscal-verify-local")).fire();return null;});
            waitUntil(() -> verified.get() && javafx.stage.Window.getWindows().stream().anyMatch(w -> {
                var button = w.getScene().lookup("#fiscal-verify-local");
                return button != null && button.isVisible() && !button.isDisabled();
            }));
            assertEquals(0,unexpected.get());
        }finally{releaseSignature.countDown();fx(()->{javafx.stage.Window.getWindows().stream().filter(w->w instanceof javafx.stage.Stage).toList().forEach(w->((javafx.stage.Stage)w).close());return null;});server.stop(0);}
    }
    @Test void devolucionSeOperaConTecladoNumericoRevisaAntesDeGuardarYNoEnviaAutomaticamente()throws Exception {
        try(var fixture=new AdjustmentUiFixture()){
            VBox root=adjustmentView(fixture);
            fx(()->{var field=(TextField)root.lookup("#adjustment-search");field.setText("FE123");field.fireEvent(new javafx.event.ActionEvent());return null;});
            waitUntil(()->((Label)root.lookup("#adjustment-source")).getText().contains("FE123"));
            fx(()->{assertTrue(((Button)root.lookup("#adjustment-save")).isDisabled());var operation=root.lookup("#adjustment-kind");
                press(operation,KeyCode.NUMPAD3);assertTrue(((javafx.scene.control.TableView<?>)root.lookup("#adjustment-lines")).getColumns().getLast().isVisible());
                press(operation,KeyCode.NUMPAD1);press(operation,KeyCode.ENTER);var table=(javafx.scene.control.TableView<?>)root.lookup("#adjustment-lines");assertEquals(0,table.getSelectionModel().getSelectedIndex());press(table,KeyCode.ADD);root.applyCss();root.layout();press(table,KeyCode.ENTER);return null;});
            waitUntil(()->root.lookup("#adjustment-decimal-editor")!=null);
            fx(()->{var editor=(TextField)root.lookup("#adjustment-decimal-editor");editor.setText("1,5");press(editor,KeyCode.ENTER);return null;});
            fx(()->{press(root.lookup("#adjustment-observation"),KeyCode.ENTER);return null;});
            waitUntil(()->!((Button)root.lookup("#adjustment-save")).isDisabled());assertEquals(1,fixture.reviews.get());assertEquals(0,fixture.saves.get());assertTrue(fixture.request.get().contains("\"quantity\":1.5"));
            fx(()->{assertTrue(((Label)root.lookup("#adjustment-totals")).getText().contains("NC1"));snapshot(root,"adjustments-wide",1150,1150);snapshot(root,"adjustments-narrow",760,1320);press(root.lookup("#adjustment-save"),KeyCode.ENTER);return null;});
            waitUntil(()->fixture.saves.get()==1&&((javafx.scene.control.TableView<?>)root.lookup("#adjustment-history")).getItems().size()==1&&!((Button)root.lookup("#adjustment-review")).isDisabled());
            assertEquals(0,fixture.unexpected.get());
            fx(()->{assertTrue(((Button)root.lookup("#adjustment-save")).isDisabled());assertFalse(((Button)root.lookup("#adjustment-send")).isDisabled());return null;});
        }
    }
    @Test void anulacionRequiereConfirmacionExplicitaYSeConfirmaConFlechasYEnter()throws Exception {
        try(var fixture=new AdjustmentUiFixture()){
            VBox root=adjustmentView(fixture);fx(()->{var field=(TextField)root.lookup("#adjustment-search");field.setText("FE123");field.fireEvent(new javafx.event.ActionEvent());return null;});
            waitUntil(()->((Label)root.lookup("#adjustment-source")).getText().contains("FE123"));
            fx(()->{press(root.lookup("#adjustment-kind"),KeyCode.NUMPAD2);assertFalse(((javafx.scene.control.TableView<?>)root.lookup("#adjustment-lines")).isEditable());press(root.lookup("#adjustments-pane"),KeyCode.F6);return null;});
            waitUntil(()->!((Button)root.lookup("#adjustment-save")).isDisabled());
            fx(()->{press(root.lookup("#adjustments-pane"),KeyCode.F8);return null;});
            waitUntil(()->javafx.stage.Window.getWindows().stream().anyMatch(w->w.getScene().getRoot() instanceof javafx.scene.control.DialogPane));assertEquals(0,fixture.saves.get());
            fx(()->{var w=javafx.stage.Window.getWindows().stream().filter(v->v.getScene().getRoot() instanceof javafx.scene.control.DialogPane).findFirst().orElseThrow();press(w.getScene().getRoot(),KeyCode.ENTER);return null;});
            assertEquals(0,fixture.saves.get());
            fx(()->{press(root.lookup("#adjustments-pane"),KeyCode.F8);return null;});
            waitUntil(()->javafx.stage.Window.getWindows().stream().anyMatch(w->w.getScene().getRoot() instanceof javafx.scene.control.DialogPane));
            fx(()->{var w=javafx.stage.Window.getWindows().stream().filter(v->v.getScene().getRoot() instanceof javafx.scene.control.DialogPane).findFirst().orElseThrow();press(w.getScene().getRoot(),KeyCode.RIGHT);press(w.getScene().getRoot(),KeyCode.ENTER);return null;});
            waitUntil(()->fixture.saves.get()>0);assertEquals(1,fixture.saves.get());assertEquals(0,fixture.unexpected.get());
        }finally{fx(()->{javafx.stage.Window.getWindows().stream().filter(w->w instanceof javafx.stage.Stage).toList().forEach(w->((javafx.stage.Stage)w).close());return null;});}
    }
    private static VBox adjustmentView(AdjustmentUiFixture fixture)throws Exception{return fx(()->{VBox root=new VBox(new com.posdesktop.pos.fiscal.AdjustmentsPane(new PosApiClient(fixture.url()),true,true));var scene=new Scene(root,1150,1000);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());root.applyCss();root.layout();return root;});}
    private static void press(Node node,KeyCode key){Event.fireEvent(node,new KeyEvent(KeyEvent.KEY_PRESSED,"","",key,false,false,false,false));}
    private static void waitUntil(Callable<Boolean> condition) throws Exception {for(int i=0;i<150;i++){if(fx(condition))return;Thread.sleep(30);}fail("La vista fiscal no terminó de actualizarse.");}
    @Test
    void borradorDianUsaValoresFiscalesPorDefectoYGuardaSinPedirEnvio() throws Exception {
        AtomicReference<String> sent=new AtomicReference<>(),saved=new AtomicReference<>();java.util.concurrent.atomic.AtomicInteger unexpected=new java.util.concurrent.atomic.AtomicInteger();
        String saleId="11111111-1111-4111-8111-111111111111",customerId="22222222-2222-4222-8222-222222222222";
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange->{String path=exchange.getRequestURI().getPath(),body;
            if(path.equals("/facturacion/dian/preparacion/PRUEBAS"))body="{\"success\":true,\"data\":{\"environment\":\"PRUEBAS\",\"configurationVersion\":1,\"prefix\":\"PRUEBA\",\"previewNumber\":1,\"validFrom\":\"2026-01-01\",\"validUntil\":\"2026-12-31\",\"issuerName\":\"EMPRESA FICTICIA\",\"secretsConfigured\":true}}";
            else if(path.equals("/facturacion/ventas/"+saleId+"/borrador")){sent.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));body="{\"success\":true,\"data\":{\"id\":\"draft-1\",\"number\":\"PRUEBA1\",\"state\":\"BORRADOR_SIN_FIRMA\",\"xml\":\"<Invoice/>\",\"hash\":\"solo-prueba-ui\",\"readyToTransmit\":false}}";}
            else {unexpected.incrementAndGet();body="{\"success\":false,\"message\":\"Ruta inesperada\"}";}
            try(exchange){byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);}});server.start();
        try{
            VBox root=fx(()->{var detail=new PosApiClient.DetalleVentaResponse("detail",1,"ARTÍCULO DE PRUEBA",java.math.BigDecimal.ONE,new java.math.BigDecimal("100"),new java.math.BigDecimal("100"),new java.math.BigDecimal("100"));
                var sale=new PosApiClient.VentaRegistradaResponse(saleId,"VTA-PRUEBA",java.time.LocalDateTime.of(2026,10,30,10,30),new java.math.BigDecimal("100"),new java.math.BigDecimal("100"),new java.math.BigDecimal("100"),java.math.BigDecimal.ZERO,1,java.util.List.of(detail));
                var pane=new com.posdesktop.pos.fiscal.DianDraftPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort()),sale,customerId,"Cliente de prueba",r->saved.set(r.state()));
                VBox view=new VBox(pane);Scene scene=new Scene(view,1040,840);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());view.resize(1040,840);view.applyCss();view.layout();return view;});
            waitUntil(()->!((Button)root.lookup("#dian-draft-generate")).isDisabled());
            fx(()->{
                for (String id : new String[]{"#dian-payment-form", "#dian-payment-means", "#dian-line-unit"}) {
                    ((javafx.scene.control.ComboBox<?>)root.lookup(id)).getSelectionModel().selectFirst();
                }
                snapshot(root,"dian-draft-form",1040,900);
                ((Button)root.lookup("#dian-draft-generate")).fire();
                return null;
            });
            waitUntil(()->saved.get()!=null);
            assertEquals("BORRADOR_SIN_FIRMA",saved.get());
            assertTrue(sent.get().contains("\"customerResponsibilities\":\"R-99-PN\""));
            assertTrue(sent.get().contains("\"customerTaxScheme\":\"ZZ\""));
            assertTrue(sent.get().contains("EXCLUDED"));
            assertTrue(sent.get().contains(customerId));
            assertEquals(0,unexpected.get());
        }finally{server.stop(0);}
    }
    @Test void transporteDianSeOperaConTecladoSinConfundirSimulacionConAceptacionReal()throws Exception{
        var phase=new java.util.concurrent.atomic.AtomicInteger(-1);var posts=new java.util.concurrent.atomic.AtomicInteger();var failRequest=new java.util.concurrent.atomic.AtomicBoolean();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        java.util.function.Supplier<String> summary=()->{
            int p=phase.get();String state=p<=0?"PREPARADO":p==1?"RECIBIDO":p==2?"PENDIENTE":"VALIDADO";
            return "{\"id\":\"packet-1\",\"documentId\":\"signed-1\",\"mode\":\"SIMULACION\",\"state\":\"SIMULACION_"+state+"\",\"number\":\"PRUEBA1\",\"zipName\":\"z08603242180002600000001.zip\",\"trackId\":"+(p>0?"\"SIM-1\"":"null")+",\"message\":\"Prueba local sin conexion con DIAN.\",\"canSend\":"+(p==0)+",\"canQuery\":"+(p==1||p==2)+",\"updatedAt\":\"2026-11-19T12:00:00\"}";
        };
        server.createContext("/facturacion/dian/transporte",e->{String path=e.getRequestURI().getPath(),body;
            if("POST".equals(e.getRequestMethod())){posts.incrementAndGet();if(path.endsWith("/documentos/signed-1"))phase.set(0);else phase.incrementAndGet();}
            if(path.endsWith("/configuracion"))body="{\"mode\":\"SIMULACION\",\"version\":0,\"explanation\":\"Prueba local sin red. No acredita aceptacion DIAN.\"}";
            else if(path.endsWith("/documentos/signed-1")&&"GET".equals(e.getRequestMethod()))body=phase.get()<0?"[]":"["+summary.get()+"]";
            else if(path.endsWith("/packet-1"))body="{\"summary\":"+summary.get()+",\"result\":null,\"exchanges\":[]}";
            else body=summary.get();
            body=failRequest.get()?"{\"success\":false,\"message\":\"Fallo de prueba\"}":"{\"success\":true,\"data\":"+body+"}";
            try(e){byte[] bytes=body.getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(failRequest.get()?500:200,bytes.length);e.getResponseBody().write(bytes);}
        });server.start();
        try{
            VBox root=fx(()->{VBox view=new VBox(new com.posdesktop.pos.fiscal.DianTransportPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort()),"signed-1",true,()->{}));Scene scene=new Scene(view,960,720);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());return view;});
            waitUntil(()->label(root,"#dian-transport-status").getText().startsWith("Sin paquetes"));assertEquals(0,posts.get());
            fx(()->{snapshot(root,"dian-transport-empty",960,720);press(root.lookup("#dian-transport-pane"),KeyCode.F6);return null;});
            waitUntil(()->!((Button)root.lookup("#dian-transport-send")).isDisabled());
            fx(()->{press(root.lookup("#dian-transport-pane"),KeyCode.F9);return null;});
            waitUntil(()->!((Button)root.lookup("#dian-transport-query")).isDisabled());assertEquals(2,posts.get());
            fx(()->{assertTrue(((Button)root.lookup("#dian-transport-send")).isDisabled());snapshot(root,"dian-transport-wide",960,720);snapshot(root,"dian-transport-narrow",640,820);for(Node n:root.lookupAll(".fiscal-flow")){var row=(FlowPane)n;for(Node child:row.getChildren())assertTrue(child.getBoundsInParent().getMaxX()<=row.getWidth()+1);}press(root.lookup("#dian-transport-pane"),KeyCode.F10);return null;});
            waitUntil(()->label(root,"#dian-transport-status").getText().contains("pendiente"));
            fx(()->{press(root.lookup("#dian-transport-pane"),KeyCode.F10);return null;});
            waitUntil(()->label(root,"#dian-transport-status").getText().contains("validado"));
            fx(()->{assertTrue(label(root,"#dian-transport-status").getText().contains("Simulación local"));assertTrue(((Button)root.lookup("#dian-transport-query")).isDisabled());assertTrue(((Button)root.lookup("#dian-transport-send")).isDisabled());snapshot(root,"dian-transport-simulation-result",960,720);return null;});assertEquals(4,posts.get());
            failRequest.set(true);fx(()->{((Button)root.lookup("#dian-transport-pane").lookupAll(".ghost-button").stream().filter(n->n instanceof Button b&&"Actualizar".equals(b.getText())).findFirst().orElseThrow()).fire();return null;});
            waitUntil(()->label(root,"#dian-transport-status").getText().contains("Actualizar para revisar"));
        }finally{server.stop(0);}
    }
    @Test void entregaFiscalPermiteSimularConF9SinEnviarAlAbrirYConservaResultado()throws Exception{
        var mails=new java.util.concurrent.atomic.AtomicInteger();var request=new AtomicReference<String>();HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/facturacion/entrega",e->{String path=e.getRequestURI().getPath(),body;
            String mail="{\"id\":\"mail-1\",\"recipient\":\"cliente@example.test\",\"mode\":\"SIMULACION\",\"state\":\"SIMULADO\",\"message\":\"Entrega simulada localmente. No se envio ningun correo.\",\"bundleHash\":\"hash-prueba\",\"createdAt\":\"2026-11-19T12:00:00\"}";
            if(path.endsWith("/correo")){request.set(new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));mails.incrementAndGet();body=mail;}
            else body="{\"recipient\":\"cliente@example.test\",\"mode\":\"SIMULACION\",\"history\":"+(mails.get()>0?"["+mail+"]":"[]")+",\"responses\":[]}";
            try(e){byte[] bytes=("{\"success\":true,\"data\":"+body+"}").getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);}
        });server.start();try{
            VBox root=fx(()->{VBox view=new VBox(new com.posdesktop.pos.fiscal.FiscalDeliveryPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort()),"document-1","PRUEBA1",true));Scene scene=new Scene(view,1000,740);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());return view;});
            waitUntil(()->!((Button)root.lookup("#fiscal-delivery-send")).isDisabled());assertEquals(0,mails.get());
            fx(()->{assertEquals("cliente@example.test",((TextField)root.lookup("#fiscal-delivery-email")).getText());snapshot(root,"fiscal-delivery-wide",1000,740);snapshot(root,"fiscal-delivery-narrow",640,900);for(Node n:root.lookupAll(".fiscal-flow")){var row=(FlowPane)n;for(Node child:row.getChildren())assertTrue(child.getBoundsInParent().getMaxX()<=row.getWidth()+1);}press(root.lookup("#fiscal-delivery-pane"),KeyCode.F9);return null;});
            waitUntil(()->label(root,"#fiscal-delivery-status").getText().contains("Historial actualizado"));assertEquals(1,mails.get());assertTrue(request.get().contains("cliente@example.test"));assertTrue(request.get().contains("requestId"));
            fx(()->{assertTrue(((Button)root.lookup("#fiscal-delivery-send")).isDisabled());press(root.lookup("#fiscal-delivery-pane"),KeyCode.F9);return null;});assertEquals(1,mails.get());
        }finally{server.stop(0);}
    }
    @Test void configuracionSmtpCargaSinExponerClaveYEnvuelveCampos()throws Exception{
        var saved=new AtomicReference<String>();HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/facturacion/entrega/configuracion",e->{if("PUT".equals(e.getRequestMethod()))saved.set(new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));String body="{\"success\":true,\"data\":{\"configuration\":{\"mode\":\"SIMULACION\",\"host\":\"smtp.example.test\",\"port\":587,\"security\":\"STARTTLS\",\"username\":\"test-user\",\"from\":\"sender@example.test\",\"senderName\":\"POSDesktop pruebas\",\"responseCertificateFingerprints\":[]},\"version\":1,\"passwordConfigured\":true}}";try(e){byte[] bytes=body.getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);}});server.start();
        try{VBox root=fx(()->{VBox view=new VBox(new com.posdesktop.pos.fiscal.FiscalDeliverySettingsPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort())));Scene scene=new Scene(view,1000,800);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());return view;});waitUntil(()->!((Button)root.lookup("#delivery-settings-save")).isDisabled());
            fx(()->{assertEquals("",((PasswordField)root.lookup("#delivery-smtp-password")).getText());snapshot(root,"fiscal-delivery-settings-wide",1000,850);snapshot(root,"fiscal-delivery-settings-narrow",640,1200);for(Node n:root.lookupAll(".fiscal-flow")){var row=(FlowPane)n;for(Node child:row.getChildren())assertTrue(child.getBoundsInParent().getMaxX()<=row.getWidth()+1);}((PasswordField)root.lookup("#delivery-smtp-password")).setText("TEST-ONLY-NEW-PASSWORD");((Button)root.lookup("#delivery-settings-save")).fire();return null;});waitUntil(()->saved.get()!=null&&!((Button)root.lookup("#delivery-settings-save")).isDisabled());assertTrue(saved.get().contains("TEST-ONLY-NEW-PASSWORD"));assertEquals("",fx(()->((PasswordField)root.lookup("#delivery-smtp-password")).getText()));
        }finally{server.stop(0);}
    }

    @Test void workflowKeyboardResumesOnlyExplicitlyAndRetainsResult()throws Exception{
        var posts=new java.util.concurrent.atomic.AtomicInteger();HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/facturacion/flujo",e->{boolean post="POST".equals(e.getRequestMethod());if(post)posts.incrementAndGet();String result="{\"id\":\"flow1\",\"saleId\":\"sale1\",\"kind\":\"VENTA\",\"environment\":\"PRUEBAS\",\"state\":\""+(posts.get()>0?"SIMULACION_COMPLETA":"PENDIENTE")+"\",\"phase\":\"CONSULTAR\",\"message\":\""+(posts.get()>0?"Prueba local completada. Sin aceptacion DIAN.":"Validacion pendiente")+"\",\"paper\":\"MM80\",\"canPrint\":false,\"continueAutomatically\":false,\"updatedAt\":\"2026-12-13T10:00:00\"}";try(e){byte[] bytes=("{\"success\":true,\"data\":"+(post?result:"["+result+"]")+"}").getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);}});server.start();try{
            VBox root=fx(()->{var view=new VBox(new com.posdesktop.pos.fiscal.FiscalWorkflowPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort()),true));var scene=new Scene(view,1050,650);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());return view;});
            waitUntil(()->!((Button)root.lookup("#workflow-resume")).isDisabled());assertEquals(0,posts.get());
            fx(()->{snapshot(root,"fiscal-workflow-wide",1050,650);snapshot(root,"fiscal-workflow-narrow",640,760);press(root.lookup("#fiscal-workflow-pane"),KeyCode.F9);return null;});
            waitUntil(()->label(root,"#workflow-status").getText().contains("completada"));assertEquals(1,posts.get());
        }finally{server.stop(0);}
    }
    @Test void contingencyQueueAndPaperDialogKeepActionsVisibleAndSupportKeyboard()throws Exception{
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var posts=new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/facturacion/contingencia",e->{if("POST".equals(e.getRequestMethod()))posts.incrementAndGet();String result=e.getRequestURI().getPath().endsWith("/documentos")?"[]":"[{\"id\":\"incident1\",\"environment\":\"PRUEBAS\",\"kind\":\"FACTURADOR\",\"issuerNit\":\"860324218\",\"startedAt\":\"2026-12-13T09:00:00\",\"reference\":\"SOLO TEST\",\"version\":0}]";try(e){byte[] bytes=("{\"success\":true,\"data\":"+result+"}").getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);}});server.start();var stage=fx(()->{var st=new javafx.stage.Stage();var view=new VBox(new com.posdesktop.pos.fiscal.FiscalContingencyPane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort()),true,true));var scene=new Scene(view,1050,690);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());st.setScene(scene);st.show();return st;});try{
            waitUntil(()->!((Button)stage.getScene().lookup("#contingency-paper")).isDisabled()&&label((VBox)stage.getScene().getRoot(),"#contingency-status").getText().startsWith("Activa"));
            fx(()->{var root=(VBox)stage.getScene().getRoot();snapshot(root,"fiscal-contingency-wide",1050,690);snapshot(root,"fiscal-contingency-narrow",640,800);press(root.lookup("#fiscal-contingency-pane"),KeyCode.F4);return null;});
            fx(()->{var window=javafx.stage.Window.getWindows().stream().filter(w->w!=stage&&w.getScene()!=null&&w.getScene().getRoot().lookup("#paper-transcription-dialog")!=null).findFirst().orElseThrow();var pane=(javafx.scene.control.DialogPane)window.getScene().getRoot().lookup("#paper-transcription-dialog");pane.applyCss();pane.layout();snapshot(pane,"fiscal-paper-transcription",1020,660);assertTrue(pane.getButtonTypes().stream().filter(b->b.getButtonData()==javafx.scene.control.ButtonBar.ButtonData.OK_DONE).map(pane::lookupButton).allMatch(n->n.getBoundsInParent().getMaxY()<=pane.getHeight()));((Button)pane.lookupButton(javafx.scene.control.ButtonType.CANCEL)).fire();return null;});assertEquals(0,posts.get());
        }finally{fx(()->{stage.close();return null;});server.stop(0);}
    }

    @Test void certificateConfigurationShowsPendingStateAndOnlyChecksAfterF9()throws Exception{
        var validations=new java.util.concurrent.atomic.AtomicInteger();HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/facturacion/certificados",e->{String path=e.getRequestURI().getPath(),data;
            if(path.endsWith("/validar")){validations.incrementAndGet();data="{\"id\":\"validation1\",\"passed\":false,\"certificateHash\":\"test-hash\",\"issuerNit\":\"860324218\",\"policyVersion\":1,\"checkedAt\":\"2026-12-14T15:00:00Z\",\"authority\":\"SOLO TEST\",\"chain\":[],\"revocationEvidence\":[],\"issues\":[\"Configura la autoridad ECD y su cadena.\"]}";}
            else if(path.endsWith("/preparacion"))data="{\"environment\":\"PRUEBAS\",\"certificateConfigured\":false,\"mode\":\"SIMULACION\",\"pending\":[\"Certificado PKCS#12 con clave privada.\",\"Autoridad ECD revisada.\"]}";
            else data="{\"configuration\":null,\"version\":1}";
            try(e){byte[] bytes=("{\"success\":true,\"data\":"+data+"}").getBytes(StandardCharsets.UTF_8);e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);}
        });server.start();try{
            VBox root=fx(()->{var view=new VBox(new com.posdesktop.pos.fiscal.FiscalCertificatePane(new PosApiClient("http://127.0.0.1:"+server.getAddress().getPort())));var scene=new Scene(view,1080,1100);scene.getStylesheets().add(PosDesktopFxApplication.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());return view;});
            waitUntil(()->!((Button)root.lookup("#trust-verify")).isDisabled());assertEquals(0,validations.get());
            fx(()->{assertTrue(((Button)root.lookup("#trust-save")).isDisabled());snapshot(root,"fiscal-certificate-wide",1080,1120);snapshot(root,"fiscal-certificate-narrow",640,1400);for(Node node:root.lookupAll(".fiscal-flow")){var row=(FlowPane)node;for(var child:row.getChildren())assertTrue(child.getBoundsInParent().getMaxX()<=row.getWidth()+1);}press(root.lookup("#fiscal-certificate-pane"),KeyCode.F9);return null;});
            waitUntil(()->label(root,"#trust-status").getText().contains("Corrige"));assertEquals(1,validations.get());
            fx(()->{assertTrue(((javafx.scene.control.TextArea)root.lookup("#trust-report")).getText().contains("NO HABILITADO"));((TextField)root.lookup("#trust-authority")).setText("CAMBIO SIN GUARDAR");assertTrue(((Button)root.lookup("#trust-verify")).isDisabled());assertTrue(((Button)root.lookup("#trust-save")).isDisabled());snapshot(root,"fiscal-certificate-result",1080,1120);return null;});
        }finally{server.stop(0);}
    }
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

    private static void snapshot(javafx.scene.layout.Region view, String name, double width, double height) throws Exception {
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
