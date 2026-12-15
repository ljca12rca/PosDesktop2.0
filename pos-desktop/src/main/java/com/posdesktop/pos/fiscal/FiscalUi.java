package com.posdesktop.pos.fiscal;

import com.posdesktop.pos.integration.FiscalPdfPrinter;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.function.*;

public final class FiscalUi {
    private FiscalUi() { }
    record Choice(String code,String label) { @Override public String toString() { return label; } }
    record City(String departmentCode,String department,String code,String name) { @Override public String toString() { return name; } }
    static TextField field(String id,String prompt) {
        TextField field=new TextField(); field.setId(id); field.setPromptText(prompt); field.getStyleClass().add("soft-field"); return field;
    }
    static PasswordField secret(String id) {
        PasswordField field=new PasswordField(); field.setId(id); field.setPromptText("Vacío conserva el actual"); field.getStyleClass().add("soft-field"); return field;
    }
    static Label note(String text) { Label label=new Label(text); label.setWrapText(true); label.setMinHeight(Region.USE_PREF_SIZE); label.getStyleClass().add("card-subtitle"); return label; }
    static VBox group(String label,Node input,double width) {
        Label title=new Label(label); title.getStyleClass().add("field-label"); title.setLabelFor(input);
        if (input instanceof Region region) { region.setMaxWidth(Double.MAX_VALUE); region.setPrefWidth(width); }
        VBox group=new VBox(5,title,input); group.setPrefWidth(width); group.setMinWidth(Math.min(width,150)); return group;
    }
    static FlowPane row(Node... nodes) { FlowPane row=new FlowPane(14,12,nodes); row.getStyleClass().add("fiscal-flow"); return row; }
    static VBox card(String title,Node... nodes) {
        Label heading=new Label(title); heading.getStyleClass().add("card-title");
        VBox card=new VBox(14); card.getStyleClass().add("surface-card"); card.getChildren().add(heading); card.getChildren().addAll(nodes);
        card.setMinHeight(Region.USE_PREF_SIZE); return card;
    }
    static Button button(String label,boolean primary) { Button b=new Button(label); b.getStyleClass().add(primary?"primary-button":"ghost-button"); b.setMinWidth(Region.USE_PREF_SIZE); return b; }
    static ComboBox<Choice> choices(String... pairs) {
        ComboBox<Choice> box=new ComboBox<>();
        for(int i=0;i<pairs.length;i+=2) box.getItems().add(new Choice(pairs[i],pairs[i+1]));
        return box;
    }
    static void select(ComboBox<Choice> box,String code) { box.getSelectionModel().clearSelection(); box.getItems().stream().filter(c->c.code().equals(code)).findFirst().ifPresent(box::setValue); }
    static String selected(ComboBox<Choice> box) { if(box.getValue()==null) throw new IllegalArgumentException("Completa las opciones obligatorias."); return box.getValue().code(); }
    static void status(Label label,String text,boolean error) { label.setText(text); label.getStyleClass().removeAll("status-error","status-success"); if(error) label.getStyleClass().add("status-error"); }
    static <T> void async(Supplier<T> work,Consumer<T> success,Consumer<RuntimeException> failure) {
        Thread.ofVirtual().start(()->{ try { T value=work.get(); Platform.runLater(()->success.accept(value)); }
            catch(RuntimeException error) { Platform.runLater(()->failure.accept(error)); } });
    }
    static List<City> cities() {
        try(var input=FiscalUi.class.getResourceAsStream("/com/posdesktop/pos/catalogos/municipios-colombia.csv");
            var reader=new BufferedReader(new InputStreamReader(Objects.requireNonNull(input),StandardCharsets.UTF_8))) {
            return reader.lines().skip(1).map(s->s.split(";",-1)).filter(a->a.length==4).map(a->new City(a[0],a[1],a[0]+a[2],a[3])).toList();
        } catch(IOException error) { throw new IllegalStateException("No se pudo cargar el catálogo local de municipios."); }
    }

    public static void showPdfPreview(
            Window owner,
            byte[] pdfBytes,
            List<byte[]> pagePngs,
            String docLabel,
            String paper,
            boolean autoPrint,
            String documentId,
            Consumer<String> onPrinted,
            Consumer<String> onPrintError
    ) {
        Stage stage = new Stage();
        if (owner != null) stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.initStyle(StageStyle.TRANSPARENT);

        StackPane root = new StackPane();
        root.getStyleClass().add("dialog-host");
        root.setPadding(new Insets(20));

        VBox shell = new VBox(14);
        shell.getStyleClass().add("receipt-preview-shell");
        shell.setAlignment(Pos.CENTER);

        String safeLabel = (docLabel == null || docLabel.isBlank()) ? "Documento DIAN" : docLabel;
        Label title = new Label("Previsualización · " + safeLabel);
        title.getStyleClass().add("receipt-preview-title");

        Label printStatus = new Label(autoPrint
                ? "Enviando comprobante automáticamente a la impresora..."
                : "Previsualización lista (no requiere impresora conectada).");
        printStatus.getStyleClass().add("receipt-preview-status");

        VBox pagesBox = new VBox(12);
        pagesBox.setAlignment(Pos.CENTER);
        pagesBox.setPadding(new Insets(8));
        double previewWidth = "A4".equalsIgnoreCase(paper) ? 520 : 340;
        for (byte[] png : pagePngs) {
            Image image = new Image(new ByteArrayInputStream(png));
            ImageView view = new ImageView(image);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            view.setFitWidth(Math.min(previewWidth, image.getWidth()));
            pagesBox.getChildren().add(view);
        }

        ScrollPane scrollPane = new ScrollPane(pagesBox);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportWidth(previewWidth + 28);
        scrollPane.setPrefViewportHeight(540);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: #ffffff;");

        Button printButton = button("Imprimir", false);
        Button closeButton = button("Cerrar", false);
        closeButton.setOnAction(e -> stage.close());

        Runnable doPrint = () -> {
            printButton.setDisable(true);
            printStatus.getStyleClass().remove("status-error");
            printStatus.setText("Enviando a la impresora...");
            async(() -> {
                try {
                    var path = Files.createTempFile("pos-fiscal-", ".pdf");
                    try {
                        Files.write(path, pdfBytes);
                        return new FiscalPdfPrinter().print(path, documentId == null ? safeLabel : documentId);
                    } finally {
                        Files.deleteIfExists(path);
                    }
                } catch (Exception ex) {
                    throw new IllegalArgumentException(ex.getMessage(), ex);
                }
            }, printer -> {
                printButton.setDisable(false);
                printStatus.getStyleClass().remove("status-error");
                printStatus.setText("Comprobante enviado a la impresora (" + printer + ").");
                if (onPrinted != null) onPrinted.accept(printer);
            }, err -> {
                printButton.setDisable(false);
                if (!printStatus.getStyleClass().contains("status-error")) {
                    printStatus.getStyleClass().add("status-error");
                }
                printStatus.setText("No fue posible imprimir automáticamente. La previsualización queda disponible.");
                if (onPrintError != null) onPrintError.accept(err.getMessage());
            });
        };
        printButton.setOnAction(e -> doPrint.run());

        HBox actions = new HBox(10, printButton, closeButton);
        actions.setAlignment(Pos.CENTER);

        shell.getChildren().addAll(title, scrollPane, printStatus, actions);
        root.getChildren().add(shell);

        Scene scene = new Scene(root, previewWidth + 96, 740);
        scene.getStylesheets().add(FiscalUi.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());
        scene.setFill(Color.TRANSPARENT);
        scene.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ESCAPE) stage.close(); });
        stage.setScene(scene);
        stage.setOnShown(e -> Platform.runLater(() -> {
            closeButton.requestFocus();
            if (autoPrint) doPrint.run();
        }));
        stage.show();
    }
}
