package com.posdesktop.pos.fiscal;

import com.posdesktop.pos.invoicing.domain.*;
import javafx.collections.FXCollections;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Window;
import java.math.BigDecimal;
import java.util.*;

/** Explicit classification: an empty selection never means exemption. Unit prices exclude tax. */
public final class SaleTaxEditor {
    private SaleTaxEditor() { }
    public static Optional<List<FiscalInvoice.Tax>> show(Window owner,List<FiscalInvoice.Tax> initial){
        Dialog<List<FiscalInvoice.Tax>> dialog=new Dialog<>();dialog.initOwner(owner);dialog.setTitle("Impuestos del artículo");
        dialog.getDialogPane().setId("sale-tax-dialog");
        if(owner!=null&&owner.getScene()!=null)dialog.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        var treatment=new ComboBox<>(FXCollections.observableArrayList("Selecciona tratamiento","IVA 19 %","IVA 5 %","Exento · IVA 0 %","Excluido · sin IVA","Otros tributos sin IVA"));
        treatment.setId("sale-tax-treatment");treatment.setAccessibleText("Tratamiento tributario del artículo");
        treatment.getSelectionModel().select("Excluido · sin IVA");treatment.setMaxWidth(Double.MAX_VALUE);
        var rates=new LinkedHashMap<String,TextField>();var names=Map.of("03","ICA","04","INC","35","ICUI");
        VBox fields=new VBox(10,new Label("El valor unitario es el precio SIN impuestos. El total suma los tributos seleccionados."),new Label("Tratamiento del artículo *"),treatment);
        fields.setPrefWidth(500);fields.setStyle("-fx-padding: 16;");
        for(String id:List.of("03","04","35")){var input=new TextField();input.getStyleClass().add("soft-field");input.setId("sale-tax-rate-"+id);input.setPromptText("Tarifa %; vacío si no aplica");var label=new Label(names.get(id)+" (%)");label.setLabelFor(input);rates.put(id,input);fields.getChildren().add(new VBox(4,label,input));}
        for(var t:initial){if("01".equals(t.schemeId()))treatment.getSelectionModel().select(t.treatment()==FiscalInvoice.Treatment.EXCLUDED?4:t.treatment()==FiscalInvoice.Treatment.EXEMPT?3:t.percent().compareTo(new BigDecimal("19"))==0?1:2);else if(rates.containsKey(t.schemeId()))rates.get(t.schemeId()).setText(t.percent().toPlainString());}
        if(!initial.isEmpty()&&initial.stream().noneMatch(t->"01".equals(t.schemeId())))treatment.getSelectionModel().select(5);
        Label error=new Label();error.setWrapText(true);error.setStyle("-fx-text-fill: #b42318;");fields.getChildren().add(error);
        fields.getChildren().stream().filter(n->n instanceof Label).forEach(n->((Label)n).setWrapText(true));
        var save=new ButtonType("Guardar · Enter",ButtonBar.ButtonData.OK_DONE);dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,save);dialog.getDialogPane().setContent(fields);
        dialog.getDialogPane().lookupButton(save).getStyleClass().add("primary-button");dialog.getDialogPane().lookupButton(ButtonType.CANCEL).getStyleClass().add("ghost-button");
        List<FiscalInvoice.Tax> selected=new ArrayList<>();
        dialog.getDialogPane().lookupButton(save).addEventFilter(javafx.event.ActionEvent.ACTION,event->{try{
            selected.clear();int choice=treatment.getSelectionModel().getSelectedIndex();if(choice==0)throw new IllegalArgumentException("Selecciona el tratamiento tributario.");
            if(choice<5)selected.add(new FiscalInvoice.Tax(choice==4?FiscalInvoice.Treatment.EXCLUDED:choice==3?FiscalInvoice.Treatment.EXEMPT:FiscalInvoice.Treatment.TAXED,"01","IVA",choice==1?new BigDecimal("19"):choice==2?new BigDecimal("5"):BigDecimal.ZERO));
            for(var r:rates.entrySet())if(!r.getValue().getText().isBlank())selected.add(new FiscalInvoice.Tax(FiscalInvoice.Treatment.TAXED,r.getKey(),names.get(r.getKey()),new BigDecimal(r.getValue().getText().trim().replace(',','.'))));
            if(selected.isEmpty())throw new IllegalArgumentException("Indica al menos un tributo o elige exento/excluido.");SaleTaxes.validate(selected);
        }catch(RuntimeException failure){error.setText(failure instanceof NumberFormatException?"Escribe una tarifa numérica válida.":failure.getMessage());event.consume();}});
        dialog.setResultConverter(button->button==save?List.copyOf(selected):null);return dialog.showAndWait();
    }
    public static String description(List<FiscalInvoice.Tax> taxes){return taxes.isEmpty()?"Sin impuestos · F4":String.join(" + ",taxes.stream().map(t->t.treatment()==FiscalInvoice.Treatment.EXCLUDED?"Excluido":t.treatment()==FiscalInvoice.Treatment.EXEMPT?"Exento":t.schemeName()+" "+t.percent().toPlainString()+" %").toList());}
}
