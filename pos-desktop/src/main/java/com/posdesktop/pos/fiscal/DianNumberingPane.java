package com.posdesktop.pos.fiscal;
import static com.posdesktop.pos.fiscal.FiscalUi.*;
import com.posdesktop.pos.integration.PosApiClient;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.beans.property.SimpleBooleanProperty;
public final class DianNumberingPane extends VBox {
    private PosApiClient.DianSequence current;
    public DianNumberingPane(PosApiClient api){super(10);
        var environment=choices("PRUEBAS","Pruebas","PRODUCCION","Producción");environment.getSelectionModel().selectFirst();
        var next=field("dian-next-number","Siguiente número disponible en DIAN");var message=note("Carga la numeración después de guardar la configuración del ambiente.");
        var busy=new SimpleBooleanProperty();var ready=new SimpleBooleanProperty();Button reload=button("Consultar numeración",false),save=button("Guardar consecutivo",true);
        save.disableProperty().bind(busy.or(ready.not()));reload.disableProperty().bind(busy);environment.disableProperty().bind(busy);next.disableProperty().bind(busy);
        Runnable load=()->{ready.set(false);busy.set(true);async(()->api.consultarNumeracionDian(selected(environment)),r->{current=r;next.setText(Long.toString(r.next()));busy.set(false);ready.set(true);status(message,r.prefix()+" · Resolución "+r.resolution()+" · Rango "+r.from()+" a "+r.until()+(r.configured()?" · Configurada":" · Pendiente de confirmar"),false);},error->{busy.set(false);status(message,error.getMessage(),true);});};
        reload.setOnAction(e->load.run());environment.setOnAction(e->{ready.set(false);next.clear();load.run();});
        save.setOnAction(e->{try{long value=Long.parseLong(next.getText().trim());busy.set(true);async(()->api.guardarNumeracionDian(selected(environment),value,current.version(),current.context()),r->{busy.set(false);current=r;status(message,"Siguiente número guardado. No se permiten retrocesos.",false);},error->{busy.set(false);ready.set(false);status(message,error.getMessage()+" Consulta nuevamente.",true);});}catch(NumberFormatException error){status(message,"Ingresa un entero positivo sin prefijo.",true);}});
        next.setOnAction(e->{if(!save.isDisabled())save.fire();});
        getChildren().add(card("Consecutivo de emisión DIAN",note("Indica el siguiente número libre de la resolución. No es el número de previsualización. Cada emisión lo reserva antes de enviar."),row(group("Ambiente",environment,220),group("Siguiente consecutivo",next,230),reload,save),message));
    }
}
