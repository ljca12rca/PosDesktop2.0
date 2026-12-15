package com.posdesktop.pos.fiscal;

import static com.posdesktop.pos.fiscal.FiscalUi.*;
import com.posdesktop.pos.integration.PosApiClient;
import javafx.beans.property.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** Configuracion nueva sin reetiquetar la pantalla ni las credenciales Dataico existentes. */
public final class FiscalSettingsPane extends VBox {
    private final PosApiClient api;
    private final Label status=note("Cargando configuración…"),secretState=note(""),providerState=note("");
    private final Label saveStatus=note("");
    private final ComboBox<Choice> provider=choices("DATAICO","Dataico","DIAN_DIRECT","DIAN directa");
    private final ComboBox<Choice> environment=choices("PRUEBAS","Pruebas / habilitación","PRODUCCION","Producción");
    private final ComboBox<Choice> nature=choices("1","Persona jurídica","2","Persona natural");
    private final ComboBox<Choice> tax=choices("01","IVA","04","INC","ZA","IVA e INC","ZZ","No aplica");
    private final ComboBox<Choice> department=new ComboBox<>();
    private final ComboBox<City> city=new ComboBox<>();
    private final Map<String,TextField> fields=new LinkedHashMap<>();
    private final PasswordField technicalKey=secret("dian-technical-key"),pin=secret("dian-software-pin"),password=secret("dian-certificate-password");
    private final DatePicker validFrom=new DatePicker(),validUntil=new DatePicker();
    private final BooleanProperty busy=new SimpleBooleanProperty();
    private final BooleanProperty loadedReady=new SimpleBooleanProperty(),providerReady=new SimpleBooleanProperty(),providerBusy=new SimpleBooleanProperty();
    private final Button save=button("Guardar configuración",true),reload=button("Recargar",false);
    private PosApiClient.DianSettingsResponse loaded;
    private PosApiClient.FiscalProviderResponse loadedProvider;
    private Path certificate;
    private final Label certificateLabel=note("No se seleccionó un archivo nuevo.");
    private final List<City> cities=FiscalUi.cities();

    public FiscalSettingsPane(PosApiClient api) {
        this(api, "PRUEBAS", ignored -> {});
    }

    public FiscalSettingsPane(PosApiClient api, String initialEnvironment, Consumer<String> onEnvironmentLoaded) {
        super(18); this.api=api; setId("fiscal-settings-pane"); setMinHeight(Region.USE_PREF_SIZE);
        provider.setId("fiscal-provider"); environment.setId("dian-settings-environment");
        Button saveProvider=button("Guardar selección",false); saveProvider.setId("fiscal-provider-save");
        provider.disableProperty().bind(providerBusy.or(providerReady.not())); saveProvider.disableProperty().bind(providerBusy.or(providerReady.not()));
        saveProvider.setOnAction(e->{ if(loadedProvider==null||provider.getValue()==null) return; providerBusy.set(true);
            async(()->api.guardarProveedorFiscal(selected(provider),loadedProvider.version()),r->{loadedProvider=r;providerBusy.set(false);providerState.setText("Selección guardada. Los nuevos documentos usan el ambiente y transporte configurados.");},error->{providerBusy.set(false);providerState.setText("No se confirmó la selección: "+error.getMessage()+" Vuelve a abrir la vista para recargar.");}); });
        VBox mode=card("Proveedor para nuevas ventas",row(group("Proveedor",provider,330),saveProvider),
                note("Dataico conserva el envío actual. DIAN directa permite preparar, firmar y probar documentos desde Documentos fiscales; el envío real requiere un certificado que supere la validación de confianza y revocación."),providerState);
        for(String id:List.of("name","nit","dv","email","street","duties","software-name","software-id","test-set-id","provider-nit","provider-dv","prefix","resolution","range-from","range-to","preview-number"))
            fields.put(id,field("dian-"+id,""));
        fields.get("duties").setPromptText("Ej. R-99-PN; códigos separados por ;");
        fields.get("software-id").setPromptText("UUID entregado por DIAN"); fields.get("test-set-id").setPromptText("UUID requerido para preparar ZIP");
        fields.get("preview-number").setPromptText("No reserva un consecutivo");
        cities.stream().map(c->new Choice(c.departmentCode(),c.department())).distinct().sorted(Comparator.comparing(Choice::label)).forEach(department.getItems()::add);
        department.valueProperty().addListener((observable, previous, current)->{
            city.setValue(null);
            city.getItems().setAll(current == null ? List.of()
                    : cities.stream().filter(c -> c.departmentCode().equals(current.code())).toList());
        });
        city.disableProperty().bind(department.valueProperty().isNull());
        Button sameIssuer=button("Usar NIT del emisor",false); sameIssuer.setOnAction(e->{fields.get("provider-nit").setText(text("nit"));fields.get("provider-dv").setText(text("dv"));});
        VBox issuer=card("Emisor y domicilio fiscal",row(group("Nombre o razón social *",fields.get("name"),340),group("Naturaleza *",nature,210),group("NIT sin DV *",fields.get("nit"),190),group("DV *",fields.get("dv"),75)),
                row(group("Correo electrónico RUT *",fields.get("email"),300),group("Dirección *",fields.get("street"),300),group("Departamento *",department,220),group("Municipio *",city,230)),
                row(group("Responsabilidades fiscales *",fields.get("duties"),340),group("Régimen tributario *",tax,240)),note("País: Colombia. Indica las responsabilidades y el correo de recepción registrados en el RUT."));
        VBox software=card("Software registrado en DIAN",row(group("Nombre del software *",fields.get("software-name"),260),group("Software ID *",fields.get("software-id"),360),group("TestSetId",fields.get("test-set-id"),360)),
                row(group("NIT del proveedor de software *",fields.get("provider-nit"),260),group("DV *",fields.get("provider-dv"),75),sameIssuer));
        VBox numbering=card("Resolución y numeración",row(group("Prefijo",fields.get("prefix"),150),group("Resolución *",fields.get("resolution"),250),group("Válida desde *",validFrom,200),group("Válida hasta *",validUntil,200)),
                row(group("Rango desde *",fields.get("range-from"),200),group("Rango hasta *",fields.get("range-to"),200),group("Número para previsualizar *",fields.get("preview-number"),260)),
                note("La previsualización no consume números de producción. Los borradores no acreditan emisión ni aceptación DIAN."));
        Button choose=button("Seleccionar certificado .p12 / .pfx",false); choose.setId("dian-certificate-choose");
        choose.setOnAction(e->{var chooser=new FileChooser();chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PKCS#12","*.p12","*.pfx"));
            var file=chooser.showOpenDialog(getScene().getWindow()); if(file!=null) {certificate=file.toPath();certificateLabel.setText(file.getName());}});
        VBox credentials=card("Credenciales protegidas",secretState,row(group("Nueva clave técnica",technicalKey,300),group("Nuevo Software PIN",pin,240)),
                row(choose,certificateLabel,group("Contraseña del nuevo certificado",password,290)),
                note("Vacío conserva cada secreto existente. Las claves y el certificado se guardan cifrados en el servidor; no se muestran al recargar."));
        save.setId("dian-settings-save"); reload.setId("dian-settings-reload"); status.setId("dian-settings-status");
        saveStatus.setId("dian-settings-save-status");
        saveStatus.textProperty().addListener((observable, previous, current) -> saveStatus.setManaged(!current.isBlank()));
        saveStatus.setManaged(false);
        save.disableProperty().bind(busy.or(loadedReady.not()));
        reload.disableProperty().bind(busy); environment.disableProperty().bind(busy);
        var editingDisabled = busy.or(loadedReady.not());
        issuer.disableProperty().bind(editingDisabled);software.disableProperty().bind(editingDisabled);
        numbering.disableProperty().bind(editingDisabled);credentials.disableProperty().bind(editingDisabled);
        reload.setOnAction(e->load()); save.setOnAction(e->save());
        getChildren().addAll(mode,transportSettings(),new FiscalDeliverySettingsPane(api),new DianNumberingPane(api),new FiscalWorkflowSettingsPane(api),new FiscalCertificatePane(api),card("Configuración DIAN por ambiente",row(group("Ambiente",environment,320),reload),status),issuer,software,numbering,credentials,row(save),saveStatus);
        this.onEnvironmentLoaded = onEnvironmentLoaded;
        environment.valueProperty().addListener((observable, previous, current) -> { if (current != null) load(); });
        if (initialEnvironment != null && !initialEnvironment.isBlank()) {
            select(environment, initialEnvironment);
            load();
        }
        async(api::consultarProveedorFiscal,r->{loadedProvider=r;providerReady.set(true);select(provider,r.provider());providerState.setText("Proveedor activo: "+r.provider()+". La selección se conserva para nuevas ventas.");},error->providerState.setText("No se pudo consultar el proveedor: "+error.getMessage()+" Vuelve a abrir esta vista para reintentar."));
    }
    private VBox transportSettings(){
        ComboBox<Choice> transport=choices("SIMULACION","Simulación local · sin red","HABILITACION","DIAN · habilitación","PRODUCCION","DIAN · producción");transport.setId("dian-transport-mode");
        Label message=note("Cargando transporte…");Button store=button("Guardar modo",false),refresh=button("Recargar modo",false);var working=new SimpleBooleanProperty();var ready=new SimpleBooleanProperty();
        final PosApiClient.DianTransportSettings[] current={null};
        transport.disableProperty().bind(working.or(ready.not()));store.disableProperty().bind(working.or(ready.not()));refresh.disableProperty().bind(working);
        Runnable loadMode=()->{working.set(true);async(api::consultarTransporteDian,r->{current[0]=r;select(transport,r.mode());message.setText(r.explanation());ready.set(true);working.set(false);if(environment.getValue()==null)select(environment,"PRODUCCION".equals(r.mode())?"PRODUCCION":"PRUEBAS");},error->{working.set(false);status(message,error.getMessage(),true);if(environment.getValue()==null)select(environment,"PRUEBAS");});};
        refresh.setOnAction(e->loadMode.run());store.setOnAction(e->{working.set(true);async(()->api.guardarTransporteDian(selected(transport),current[0].version()),r->{current[0]=r;working.set(false);status(message,"Modo guardado. "+r.explanation(),false);},error->{working.set(false);ready.set(false);status(message,error.getMessage()+" Recarga el modo antes de guardar.",true);});});
        loadMode.run();return card("Transporte DIAN en PRUEBAS",row(group("Modo para nuevos paquetes",transport,330),store,refresh),message,note("Los paquetes existentes conservan su destino. El transporte real requiere completar la confianza y revocacion del certificado; SIMULACION nunca abre conexiones."));
    }
    private final Consumer<String> onEnvironmentLoaded;

    private void load() {
        String target = selected(environment);
        loadedReady.set(false);
        busy.set(true);
        showFeedback("Cargando configuración de " + target + "…", false);
        async(() -> {
            var response = api.consultarConfiguracionDian(target);
            if (response == null || !target.equals(response.environment())) {
                throw new IllegalStateException("La API no devolvió la configuración del ambiente solicitado.");
            }
            return response;
        }, response -> {
            loaded = response;
            clear();
            apply(response);
            loadedReady.set(true);
            busy.set(false);
            onEnvironmentLoaded.accept(target);
            showFeedback(target + " cargada. " + (response.configuration() == null
                    ? "Este ambiente todavía no tiene configuración guardada."
                    : "Se muestran los datos guardados en la API."), false);
        }, error -> {
            busy.set(false);
            showFeedback("No se pudo confirmar la carga de " + target + ". " + error.getMessage()
                    + " Pulsa Recargar para volver a consultar.", true);
        });
    }
    private void clear() { fields.values().forEach(TextField::clear);technicalKey.clear();pin.clear();password.clear();certificate=null;certificateLabel.setText("No se seleccionó un archivo nuevo.");
        nature.getSelectionModel().clearSelection();tax.getSelectionModel().clearSelection();department.getSelectionModel().clearSelection();city.getItems().clear();validFrom.setValue(null);validUntil.setValue(null);secretState.setText(""); }
    private void apply(PosApiClient.DianSettingsResponse response) {
        secretState.setText("Clave técnica: "+flag(response.technicalKeyConfigured())+" · PIN: "+flag(response.softwarePinConfigured())+" · Certificado: "+flag(response.certificateConfigured()));
        var c=response.configuration(); if(c==null)return; var p=c.issuer();
        set("name",p.name());set("nit",p.identification());set("dv",p.checkDigit());set("email",p.email());set("street",p.address().street());set("duties",p.taxResponsibilities());select(nature,c.issuerOrganization());select(tax,p.taxSchemeId());
        select(department,p.address().departmentCode());city.getItems().stream().filter(v->v.code().equals(p.address().cityCode())).findFirst().ifPresent(city::setValue);
        set("software-name",c.softwareName());set("software-id",c.softwareId());set("test-set-id",c.testSetId());set("provider-nit",c.providerNit());set("provider-dv",c.providerDv());
        var n=c.numbering();set("prefix",n.prefix());set("resolution",n.resolution());set("range-from",Long.toString(n.rangeFrom()));set("range-to",Long.toString(n.rangeUntil()));set("preview-number",Long.toString(c.previewNumber()));validFrom.setValue(n.validFrom());validUntil.setValue(n.validUntil());
    }
    private void save() {
        try {
            if(loaded==null||department.getValue()==null||city.getValue()==null||validFrom.getValue()==null||validUntil.getValue()==null) throw new IllegalArgumentException("Completa el domicilio y las fechas obligatorias.");
            var address=new PosApiClient.DianAddress(text("street"),city.getValue().code(),city.getValue().name(),selected(department),department.getValue().label(),"CO");
            var party=new PosApiClient.DianParty("31",text("nit"),text("dv"),text("name"),text("email").isBlank()?null:text("email"),text("duties"),selected(tax),tax.getValue().label(),address);
            UUID.fromString(text("software-id")); if(!text("test-set-id").isEmpty())UUID.fromString(text("test-set-id"));
            var n=new PosApiClient.DianNumbering(text("prefix"),text("resolution"),validFrom.getValue(),validUntil.getValue(),Long.parseLong(text("range-from")),Long.parseLong(text("range-to")));
            var config=new PosApiClient.DianConfiguration(text("software-name"),text("software-id"),text("test-set-id").isBlank()?null:text("test-set-id"),text("provider-nit"),text("provider-dv"),party,selected(nature),n,Long.parseLong(text("preview-number")));
            String encoded=null; if(certificate!=null) { if(Files.size(certificate)>512_000)throw new IllegalArgumentException("El certificado no puede superar 500 KB.");encoded=Base64.getEncoder().encodeToString(Files.readAllBytes(certificate)); }
            var request=new PosApiClient.SaveDianSettings(loaded.version(),config,technicalKey.getText(),pin.getText(),encoded,password.getText());
            String target = selected(environment);
            busy.set(true);
            showFeedback("Guardando configuración de " + target + "…", false);
            async(() -> {
                var response = api.guardarConfiguracionDian(target, request);
                if (response == null || response.configuration() == null || !target.equals(response.environment())) {
                    throw new IllegalStateException("La API no confirmó el guardado en el ambiente solicitado.");
                }
                return response;
            }, response -> {
                loaded = response;
                clear();
                apply(response);
                busy.set(false);
                showFeedback("Configuración de " + target + " guardada. "
                        + (response.certificateConfigured() ? "Certificado configurado." : "Certificado pendiente."), false);
                saveStatus.getStyleClass().add("status-success");
            }, error -> {
                busy.set(false);
                showFeedback("No se pudo confirmar el guardado en " + target + ". " + error.getMessage(), true);
            });
        } catch (Exception error) {
            showFeedback(error instanceof NumberFormatException ? "Revisa el rango y el número de previsualización."
                    : "Revisa los campos: " + error.getMessage(), true);
        }
    }
    private void showFeedback(String message, boolean error) {
        status(status, message, error);
        status(saveStatus, message, error);
    }
    private String text(String key) {return fields.get(key).getText().trim();}
    private void set(String key,String value) {fields.get(key).setText(value==null?"":value);}
    private static String flag(boolean value) {return value?"configurado":"pendiente";}
}
