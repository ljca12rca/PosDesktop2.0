package com.posdesktop.pos.fiscal;
import static com.posdesktop.pos.fiscal.FiscalUi.*;
import com.posdesktop.pos.integration.PosApiClient;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
public final class FiscalWorkflowSettingsPane extends VBox {
 private PosApiClient.WorkflowSettings current;
 public FiscalWorkflowSettingsPane(PosApiClient api){super(10);setId("fiscal-workflow-settings");
  var enabled=new CheckBox("Procesar automáticamente al finalizar una venta electrónica con DIAN directa");enabled.setId("workflow-enabled");
  var email=new CheckBox("Enviar correo después de validar (requiere correo del cliente)");
  var env=choices("PRUEBAS","Pruebas","PRODUCCION","Producción");var paper=choices("MM80","80 mm","MM58","58 mm","A4","A4");
  var status=note("Cargando opciones…");var busy=new SimpleBooleanProperty();var ready=new SimpleBooleanProperty();var save=button("Guardar flujo",true);var reload=button("Recargar",false);
  save.disableProperty().bind(busy.or(ready.not()));reload.disableProperty().bind(busy);enabled.disableProperty().bind(busy.or(ready.not()));email.disableProperty().bind(enabled.disableProperty());env.disableProperty().bind(enabled.disableProperty());paper.disableProperty().bind(enabled.disableProperty());
  Runnable load=()->{busy.set(true);async(api::consultarFlujoFiscal,r->{current=r;enabled.setSelected(r.configuration().enabled());email.setSelected(r.configuration().automaticEmail());select(env,r.configuration().environment());select(paper,r.configuration().paper());ready.set(true);busy.set(false);status.setText("La simulación permite recorrer el flujo sin enviar a DIAN.");},e->{busy.set(false);status(status,e.getMessage(),true);});};
  reload.setOnAction(e->load.run());save.setOnAction(e->{busy.set(true);var request=new PosApiClient.WorkflowSettings(new PosApiClient.WorkflowConfiguration(enabled.isSelected(),selected(env),selected(paper),email.isSelected()),current.version());async(()->api.guardarFlujoFiscal(request),r->{current=r;busy.set(false);status(status,"Flujo guardado. Las operaciones iniciadas conservan sus opciones originales.",false);},error->{busy.set(false);ready.set(false);status(status,error.getMessage()+" Recarga antes de guardar.",true);});});
  getChildren().add(card("Flujo de venta DIAN",enabled,row(group("Ambiente",env,230),group("Papel",paper,180)),email,row(save,reload),status));load.run();
 }
}
