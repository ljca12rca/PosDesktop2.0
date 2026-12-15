package com.posdesktop.pos.fiscal;
import static com.posdesktop.pos.fiscal.FiscalUi.*;
import com.posdesktop.pos.integration.PosApiClient;
import javafx.beans.property.*;
import javafx.collections.*;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
public final class FiscalWorkflowPane extends VBox {
 private final PosApiClient api;
 private final ObservableList<PosApiClient.WorkflowResult> allRows=FXCollections.observableArrayList();
 private final FilteredList<PosApiClient.WorkflowResult> filteredRows=new FilteredList<>(allRows,r->true);
 private final TableView<PosApiClient.WorkflowResult> table=new TableView<>(filteredRows);
 private final Label message=note("Cargando seguimientos…");private final Label dianSummary=note("Selecciona un seguimiento para ver el detalle real de envío en la DIAN.");private final TextArea dianDetail=new TextArea();private final SimpleBooleanProperty busy=new SimpleBooleanProperty();
 private final DatePicker fromDate=new DatePicker();private final DatePicker toDate=new DatePicker();
 private final Label totalLabel=new Label("Total: $ 0");
 public FiscalWorkflowPane(PosApiClient api,boolean mayEdit){super(14);this.api=api;setId("fiscal-workflow-pane");
  table.setId("workflow-table");table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);table.setPrefHeight(260);table.getStyleClass().add("data-table");table.setPlaceholder(note("No hay operaciones. Activa el flujo en Configuración electrónica y finaliza una venta, o procesa un ajuste."));
  column("Actualizado",r->r.updatedAt().toString().replace('T',' '),150);column("Documento",r->java.util.Objects.toString(r.number(),"Pendiente")+" · "+r.environment(),160);column("Cliente",r->java.util.Objects.toString(r.customer(),""),150);column("Total",r->r.total()==null?"—":(r.creditNote()?"- ":"")+money(r.total()),100);stateColumn();column("Etapa",PosApiClient.WorkflowResult::phase,85);mailColumn();column("Resultado",PosApiClient.WorkflowResult::message,260);
  dianSummary.setId("workflow-dian-summary");
  dianDetail.setId("workflow-dian-detail");dianDetail.setEditable(false);dianDetail.setWrapText(true);dianDetail.setPrefRowCount(7);dianDetail.getStyleClass().add("soft-area");
  dianDetail.setPromptText("Aquí verás si se envió realmente a DIAN, el TrackId, el código de respuesta y las reglas reportadas.");
  table.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{if(b!=null){message.setText(b.message());loadDianDetail(b);}});
  var reload=button("Actualizar · F5",false);var resume=button("Continuar · F9",true);var evidence=button("Ver documento · F10",false);var previewPdf=button("Previsualizar PDF · F8",false);var resendMail=button("Reenviar correo",false);message.setId("workflow-status");reload.setId("workflow-reload");resume.setId("workflow-resume");evidence.setId("workflow-evidence");previewPdf.setId("workflow-preview-pdf");resendMail.setId("workflow-resend-mail");
  reload.disableProperty().bind(busy);resume.disableProperty().bind(busy.or(table.getSelectionModel().selectedItemProperty().isNull()).or(new SimpleBooleanProperty(!mayEdit)));evidence.disableProperty().bind(busy.or(table.getSelectionModel().selectedItemProperty().isNull()));previewPdf.disableProperty().bind(busy.or(table.getSelectionModel().selectedItemProperty().isNull()));resendMail.disableProperty().bind(busy.or(table.getSelectionModel().selectedItemProperty().isNull()).or(new SimpleBooleanProperty(!mayEdit)));
  reload.setOnAction(e->load());resume.setOnAction(e->{
   var r=table.getSelectionModel().getSelectedItem();if(r==null)return;
   busy.set(true);message.setText("Retomando el mismo documento…");continueWorkflow(r.id(),0);
  });
  evidence.setOnAction(e->{var r=table.getSelectionModel().getSelectedItem();if(r==null||r.documentId()==null){message.setText("Todavía no existe un documento. Revisa el motivo y continúa cuando esté resuelto.");return;}busy.set(true);async(()->api.consultarDocumentoFiscal(r.documentId()),d->{busy.set(false);FiscalDocumentsPane.showEvidence(getScene().getWindow(),api,d,mayEdit,this::load);},this::failure);});
  previewPdf.setOnAction(e->{var r=table.getSelectionModel().getSelectedItem();if(r==null||r.documentId()==null){message.setText("Todavía no existe un documento para previsualizar.");return;}busy.set(true);message.setText("Cargando previsualización PDF…");async(()->{try{byte[] pdf=api.descargarArchivoFiscal(r.documentId(),r.paper(),false);var pages=com.posdesktop.pos.integration.FiscalPdfPrinter.renderPreviewPngs(pdf);return new Object[]{pdf,pages};}catch(Exception ex){throw new IllegalStateException(ex.getMessage(),ex);}},data->{busy.set(false);message.setText(r.message());@SuppressWarnings("unchecked") var pages=(java.util.List<byte[]>)data[1];FiscalUi.showPdfPreview(getScene().getWindow(),(byte[])data[0],pages,r.number(),r.paper(),false,r.documentId(),null,null);},this::failure);});
  resendMail.setOnAction(e->resendSelectedMail());
  setOnKeyPressed(e->{if(e.getCode()==KeyCode.F5){reload.fire();e.consume();}else if(e.getCode()==KeyCode.F8){previewPdf.fire();e.consume();}else if(e.getCode()==KeyCode.F9||e.getCode()==KeyCode.ENTER&&e.getTarget()==table){resume.fire();e.consume();}else if(e.getCode()==KeyCode.F10){evidence.fire();e.consume();}});
  var saleNumber=field("workflow-sale-number","Ej. VTA-20261214-0001");var prepareDraft=button("Preparar borrador DIAN",false);
  prepareDraft.disableProperty().bind(busy.or(new SimpleBooleanProperty(!mayEdit)));
  prepareDraft.setOnAction(e->{if(saleNumber.getText().isBlank()){status(message,"Ingresa el número del comprobante local.",true);return;}busy.set(true);message.setText("Consultando venta local…");async(()->api.consultarVentaFiscal(saleNumber.getText().trim()),s->{busy.set(false);FiscalDocumentsPane.showDraft(getScene().getWindow(),api,s,null,"",r->{status(message,"Borrador "+r.number()+" guardado sin firma ni envío.",false);load();});},this::failure);});
  fromDate.setPromptText("Desde");fromDate.setPrefWidth(128);toDate.setPromptText("Hasta");toDate.setPrefWidth(128);
  var searchIcon=new SVGPath();searchIcon.setContent("M15.5 14h-.79l-.28-.27A6.471 6.471 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z");
  searchIcon.setStyle("-fx-fill: #145b58;");searchIcon.setScaleX(0.85);searchIcon.setScaleY(0.85);
  var searchDates=new Button();searchDates.setGraphic(searchIcon);searchDates.getStyleClass().add("ghost-button");searchDates.setTooltip(new Tooltip("Buscar y totalizar por fechas"));searchDates.setId("workflow-date-search");
  searchDates.disableProperty().bind(busy);searchDates.setOnAction(e->applyDateFilter());
  totalLabel.getStyleClass().add("card-title");totalLabel.setId("workflow-net-total");
  var spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);
  var toolbar=new HBox(10,reload,resume,evidence,previewPdf,resendMail,spacer,fromDate,toDate,searchDates,totalLabel);toolbar.setAlignment(Pos.CENTER_LEFT);
  getChildren().addAll(card("Seguimiento DIAN",note("Venta → reserva → firma → envío → validación → entrega. Un resultado incierto se consulta; no se repite el envío."),toolbar,table,message,new Separator(),dianSummary,dianDetail),
   card("Retomar venta existente",row(group("Número del comprobante local",saleNumber,360),prepareDraft),note("Útil si una venta quedó guardada sin iniciar el flujo DIAN.")));load();
 }
 private void continueWorkflow(String id,int polls){
  async(()->api.continuarFlujoFiscal(id),result->{
   for(int i=0;i<allRows.size();i++)if(allRows.get(i).id().equals(result.id())){allRows.set(i,result);break;}
   applyDateFilter();
   selectRowById(result.id());
   status(message,result.message(),Set.of("RECHAZADO","BLOQUEADO").contains(result.state()));
   loadDianDetail(result);
   if(result.continueAutomatically()&&polls<10){
    var pause=new javafx.animation.PauseTransition(javafx.util.Duration.seconds(3));
    pause.setOnFinished(e->continueWorkflow(id,polls+1));
    pause.play();
   }else load(id);
  },this::failure);
 }
 private void stateColumn(){
  var c=new TableColumn<PosApiClient.WorkflowResult,String>("Estado");
  c.setPrefWidth(120);
  c.setCellValueFactory(v->new ReadOnlyStringWrapper(v.getValue().state()));
  c.setCellFactory(col->new TableCell<>(){
   @Override protected void updateItem(String item,boolean empty){
    super.updateItem(item,empty);
    if(empty||item==null){setText(null);setStyle("");return;}
    setText(item);
    setAlignment(Pos.CENTER);
    setStyle("COMPLETO".equals(item)?"-fx-text-fill: #157f5c; -fx-font-weight: 700;":"-fx-text-fill: #b9382c; -fx-font-weight: 700;");
   }
  });
  table.getColumns().add(c);
 }
 private void mailColumn(){
  var c=new TableColumn<PosApiClient.WorkflowResult,String>("Correo");
  c.setPrefWidth(105);
  c.setCellValueFactory(v->new ReadOnlyStringWrapper(mailStatusLabel(v.getValue())));
  c.setCellFactory(col->new TableCell<>(){
   @Override protected void updateItem(String item,boolean empty){
    super.updateItem(item,empty);
    if(empty||item==null){setText(null);setStyle("");return;}
    setText(item);
    setAlignment(Pos.CENTER);
    setStyle("Enviado".equals(item)?"-fx-text-fill: #157f5c; -fx-font-weight: 700;":"-fx-text-fill: #b9382c; -fx-font-weight: 700;");
   }
  });
  table.getColumns().add(c);
 }
 private void column(String title,Function<PosApiClient.WorkflowResult,String> f,double width){var c=new TableColumn<PosApiClient.WorkflowResult,String>(title);c.setPrefWidth(width);c.setCellValueFactory(v->new ReadOnlyStringWrapper(f.apply(v.getValue())));table.getColumns().add(c);}
 private void load(){
  var selected=table.getSelectionModel().getSelectedItem();
  load(selected==null?null:selected.id());
 }
 private void load(String selectId){
  busy.set(true);
  async(api::listarFlujosFiscales,r->{
   allRows.setAll(r);
   applyDateFilter();
   if(!filteredRows.isEmpty()){
    if(!selectRowById(selectId))table.getSelectionModel().selectFirst();
   }else{
    dianSummary.setText("Sin seguimientos.");
    dianDetail.clear();
   }
   busy.set(false);
   if(r.isEmpty())message.setText("Aún no hay seguimientos.");
  },this::failure);
 }
 private boolean selectRowById(String id){
  if(id==null)return false;
  for(var row:filteredRows)if(id.equals(row.id())){table.getSelectionModel().select(row);table.scrollTo(row);return true;}
  return false;
 }
 private void applyDateFilter(){
  LocalDate from=fromDate.getValue(),to=toDate.getValue();
  filteredRows.setPredicate(r->{
   if(r.updatedAt()==null)return from==null&&to==null;
   LocalDate d=r.updatedAt().toLocalDate();
   return (from==null||!d.isBefore(from))&&(to==null||!d.isAfter(to));
  });
  BigDecimal sales=BigDecimal.ZERO,returns=BigDecimal.ZERO;
  for(var r:filteredRows){
   if(r.total()==null||Set.of("RECHAZADO","BLOQUEADO").contains(r.state()))continue;
   if(r.creditNote())returns=returns.add(r.total());else sales=sales.add(r.total());
  }
  BigDecimal net=sales.subtract(returns);
  totalLabel.setText("Total: "+money(net));
  totalLabel.setTooltip(new Tooltip("Ventas: "+money(sales)+" · Devoluciones: "+money(returns)+" · Neto: "+money(net)));
 }
 private static String mailStatusLabel(PosApiClient.WorkflowResult r){
  if(r.mailStatus()==null)return "—";
  return switch(r.mailStatus()){
   case "ENVIADO"->"Enviado";
   case "SIMULADO"->"Simulado";
   case "RECHAZADO"->"Rechazado";
   case "INCIERTO"->"Incierto";
   case "PENDIENTE"->"Pendiente";
   case "NO_SOLICITADO"->"No enviado";
   case "SIN_CORREO"->"Sin correo";
   default->r.mailStatus();
  };
 }
 private void resendSelectedMail(){
  var r=table.getSelectionModel().getSelectedItem();
  if(r==null||r.documentId()==null){status(message,"Todavía no existe un documento para enviar por correo.",true);return;}
  var stage=new javafx.stage.Stage();
  if(getScene()!=null)stage.initOwner(getScene().getWindow());
  stage.initModality(javafx.stage.Modality.APPLICATION_MODAL);
  stage.initStyle(javafx.stage.StageStyle.TRANSPARENT);
  var root=new StackPane();
  root.getStyleClass().add("dialog-host");
  root.setPadding(new javafx.geometry.Insets(20));
  var shell=new VBox(14);
  shell.getStyleClass().add("receipt-preview-shell");
  shell.setPrefWidth(430);
  var title=new Label("Reenviar factura por correo");
  title.getStyleClass().add("card-title");
  var subtitle=note("Documento "+(r.number()==null?"DIAN":r.number())+" · Se enviará el XML, PDF y AttachedDocument.");
  var emailField=field("workflow-resend-email","cliente@correo.com");
  emailField.setText(r.recipient()==null?"":r.recipient());
  var feedback=note("");
  feedback.setManaged(false);
  var cancel=button("Cancelar",false);
  var send=button("Enviar correo",true);
  send.setDefaultButton(true);
  cancel.setOnAction(e->stage.close());
  send.setOnAction(e->{
   String recipient=emailField.getText().trim();
   if(recipient.isEmpty()||!recipient.contains("@")){
    status(feedback,"Ingresa un correo electrónico válido.",true);
    feedback.setManaged(true);
    emailField.requestFocus();
    return;
   }
   stage.close();
   busy.set(true);
   status(message,"Enviando correo a "+recipient+"…",false);
   String paper=(r.paper()==null||r.paper().isBlank())?"MM80":r.paper();
   var req=new PosApiClient.FiscalMailRequest(java.util.UUID.randomUUID().toString(),recipient,paper);
   async(()->api.enviarCorreoFiscal(r.documentId(),req),attempt->{
    boolean err=!Set.of("ENVIADO","SIMULADO").contains(attempt.state());
    status(message,attempt.message(),err);
    load(r.id());
   },this::failure);
  });
  var actions=new HBox(10,cancel,send);
  actions.setAlignment(Pos.CENTER_RIGHT);
  shell.getChildren().addAll(title,subtitle,group("Correo del destinatario",emailField,390),feedback,actions);
  root.getChildren().add(shell);
  var scene=new javafx.scene.Scene(root,490,295);
  scene.getStylesheets().add(FiscalUi.class.getResource("/com/posdesktop/pos/mockfx/mock-theme.css").toExternalForm());
  scene.setFill(javafx.scene.paint.Color.TRANSPARENT);
  scene.setOnKeyPressed(e->{if(e.getCode()==KeyCode.ESCAPE)stage.close();});
  stage.setScene(scene);
  stage.setOnShown(e->javafx.application.Platform.runLater(()->{emailField.requestFocus();emailField.selectAll();}));
  stage.showAndWait();
 }
 private static String money(BigDecimal v){return NumberFormat.getCurrencyInstance(Locale.forLanguageTag("es-CO")).format(v==null?BigDecimal.ZERO:v);}
 private void loadDianDetail(PosApiClient.WorkflowResult row){
  if(row.submissionId()==null||row.submissionId().isBlank()){
   status(dianSummary,"Sin envío externo a la DIAN todavía (etapa: "+row.phase()+").",false);
   dianDetail.setText("Estado flujo: "+row.state()+"\nMensaje: "+row.message());
   return;
  }
  dianSummary.setText("Consultando detalle real DIAN…");
  async(()->api.consultarEnvioDian(row.submissionId()),detail->{
   var s=detail.summary();
   boolean isReal=!"SIMULACION".equals(s.mode());
   boolean isError=s.state().endsWith("RECHAZADO")||s.state().endsWith("INCIERTO");
   status(dianSummary,(isReal?"Enviado a DIAN ("+s.mode()+")":"Simulación local")+" · Estado: "+DianTransportPane.state(s.state())+" · TrackId: "+(s.trackId()==null?"sin asignar":s.trackId()),isError);
   StringBuilder sb=new StringBuilder();
   sb.append("Documento: ").append(s.number()).append(" · Archivo: ").append(s.zipName()).append('\n');
   if(detail.result()!=null){
    sb.append("Código DIAN: ").append(detail.result().code()==null?"—":detail.result().code()).append('\n');
    sb.append("Respuesta DIAN: ").append(detail.result().message()==null?"—":detail.result().message()).append('\n');
    if(!detail.result().errors().isEmpty()){
     sb.append("Reglas / Mensajes DIAN:\n");
     detail.result().errors().forEach(err->sb.append("  • ").append(err).append('\n'));
    }
   }else if(s.message()!=null){
    sb.append("Detalle: ").append(s.message()).append('\n');
   }
   if(!detail.exchanges().isEmpty()){
    sb.append("\nIntercambios SOAP:\n");
    detail.exchanges().forEach(x->sb.append("  • ").append(x.createdAt().toString().replace('T',' ')).append(" | ").append(x.action()).append(" | HTTP ").append(x.httpStatus()==null?"sin respuesta":x.httpStatus()).append(" | ").append(x.diagnosis()).append('\n'));
   }
   dianDetail.setText(sb.toString());
  },e->status(dianSummary,"No se pudo cargar el detalle DIAN: "+e.getMessage(),true));
 }
 private void failure(RuntimeException e){busy.set(false);status(message,e.getMessage(),true);}
}
