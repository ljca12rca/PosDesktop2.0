package com.posdesktop.pos.integration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PosApiClient {

    private static final Duration API_CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration API_REQUEST_TIMEOUT = Duration.ofSeconds(4);
    // La API espera a Dataico y puede reintentar una vez: cada intento admite 5 s de conexión y 30 s de lectura.
    private static final Duration ELECTRONIC_INVOICE_REQUEST_TIMEOUT = Duration.ofSeconds(90);
    private static final String AUTH_HEADER = "X-Pos-Auth";
    private final String baseUrl;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private volatile String authToken;

    public PosApiClient(String baseUrl) {
        this.baseUrl = quitarSlashFinal(baseUrl);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(API_CONNECT_TIMEOUT)
                .build();
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    public static PosApiClient createDefault() {
        return new PosApiClient(PosDesktopConfig.load().apiBaseUrl());
    }

    public AuthSessionResponse login(String username, String password) {
        AuthSessionResponse session = post(
                "/auth/login",
                new LoginRequest(username, password),
                new TypeReference<ApiResponseEnvelope<AuthSessionResponse>>() {
                }
        ).data();
        this.authToken = session.token();
        return session;
    }

    public AuthSessionResponse consultarSesionActual() {
        return get("/auth/me", new TypeReference<ApiResponseEnvelope<AuthSessionResponse>>() {
        }).data();
    }

    public void logout() {
        try {
            post("/auth/logout", new EmptyRequest(), new TypeReference<ApiResponseEnvelope<Void>>() {
            });
        } finally {
            this.authToken = null;
        }
    }

    public void clearSession() {
        this.authToken = null;
    }

    public VentaRegistradaResponse registrarVenta(RegistrarVentaRequest request) {
        return post("/ventas", request, new TypeReference<ApiResponseEnvelope<VentaRegistradaResponse>>() {
        }).data();
    }

    public List<SugerenciaArticuloResponse> sugerirArticulos(String texto, BigDecimal precio) {
        String path = "/articulos/sugerencias?q=" + encode(texto == null ? "" : texto);
        if (precio != null) path += "&precio=" + encode(precio.toPlainString());
        return get(path, new TypeReference<ApiResponseEnvelope<List<SugerenciaArticuloResponse>>>() { }).data();
    }

    public record SugerenciaArticuloResponse(String id, String nombre, BigDecimal precioBase) { }

    public VentaRegistradaResponse consultarVenta(String ventaId) {
        return get("/ventas/" + encode(ventaId), new TypeReference<ApiResponseEnvelope<VentaRegistradaResponse>>() {
        }).data();
    }

    public ResultadoFacturaElectronicaResponse emitirFacturaElectronica(String ventaId, String clienteId) {
        return post(
                "/ventas/" + encode(ventaId) + "/factura-electronica",
                new EmitirFacturaElectronicaRequest(clienteId),
                new TypeReference<ApiResponseEnvelope<ResultadoFacturaElectronicaResponse>>() {
                },
                ELECTRONIC_INVOICE_REQUEST_TIMEOUT
        ).data();
    }

    public ConfiguracionDataicoResponse consultarConfiguracionDataico() {
        return get("/configuracion/dataico", new TypeReference<ApiResponseEnvelope<ConfiguracionDataicoResponse>>() { }).data();
    }


    public record WorkflowConfiguration(boolean enabled,String environment,String paper,boolean automaticEmail){}
    public record WorkflowSettings(WorkflowConfiguration configuration,long version){}
    public record WorkflowResult(String id,String saleId,String kind,String environment,String state,String phase,String message,String documentId,String submissionId,String paper,boolean canPrint,boolean continueAutomatically,LocalDateTime updatedAt,String number,String customer,BigDecimal total,boolean creditNote,String mailStatus,String recipient){}
    public WorkflowSettings consultarFlujoFiscal(){return get("/facturacion/flujo/configuracion",new TypeReference<ApiResponseEnvelope<WorkflowSettings>>(){}).data();}
    public WorkflowSettings guardarFlujoFiscal(WorkflowSettings r){return put("/facturacion/flujo/configuracion",r,new TypeReference<ApiResponseEnvelope<WorkflowSettings>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public List<WorkflowResult> listarFlujosFiscales(){return get("/facturacion/flujo",new TypeReference<ApiResponseEnvelope<List<WorkflowResult>>>(){}).data();}
    public WorkflowResult procesarVentaDian(String sale,String customer){return workflowAction("ventas/"+encode(sale),java.util.Map.of("customerId",customer));}
    public WorkflowResult procesarAjusteDian(String id){return workflowAction("ajustes/"+encode(id),new EmptyRequest());}
    public WorkflowResult procesarContingenciaDian(String id){return workflowAction("contingencia/"+encode(id),new EmptyRequest());}
    public WorkflowResult continuarFlujoFiscal(String id){return workflowAction(encode(id)+"/continuar",new EmptyRequest());}
    private WorkflowResult workflowAction(String path,Object body){return post("/facturacion/flujo/"+path,body,new TypeReference<ApiResponseEnvelope<WorkflowResult>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public record FiscalIncident(String id,String environment,String kind,String issuerNit,LocalDateTime startedAt,LocalDateTime restoredAt,LocalDateTime deadline,LocalDateTime nextCheck,String reference,String evidenceHash,long version){@Override public String toString(){return kind+" | "+environment+" | "+startedAt+" | "+(restoredAt==null?"ACTIVA":"RESTABLECIDA");}}
    public record DeclareIncident(String requestId,String environment,String kind,LocalDateTime startedAt,String reference,String declarationPdf){}
    public record RestoreIncident(long version,LocalDateTime restoredAt){}
    public record ContingencyDocument(String id,String saleId,String number,String code,String state,LocalDateTime deadline,boolean overdue){}
    public record PaperTranscription(String requestId,String incidentId,String saleId,String customerId,LocalDateTime issuedAt,com.posdesktop.pos.invoicing.domain.FiscalInvoice.Numbering authorization,long number,List<RegistrarDetalleVentaRequest> lines,String payment,BigDecimal received,String paperPdf){}
    public List<FiscalIncident> listarContingencias(){return get("/facturacion/contingencia",new TypeReference<ApiResponseEnvelope<List<FiscalIncident>>>(){}).data();}
    public FiscalIncident declararContingencia(DeclareIncident r){return post("/facturacion/contingencia",r,new TypeReference<ApiResponseEnvelope<FiscalIncident>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public FiscalIncident restablecerContingencia(String id,RestoreIncident r){return post("/facturacion/contingencia/"+encode(id)+"/restablecer",r,new TypeReference<ApiResponseEnvelope<FiscalIncident>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public List<ContingencyDocument> listarDocumentosContingencia(String id){return get("/facturacion/contingencia/"+encode(id)+"/documentos",new TypeReference<ApiResponseEnvelope<List<ContingencyDocument>>>(){}).data();}
    public ContingencyDocument transcribirPapel(PaperTranscription r){return post("/facturacion/contingencia/papel",r,new TypeReference<ApiResponseEnvelope<ContingencyDocument>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public ContingencyDocument convertirContingenciaDian(String source,String incident){return post("/facturacion/contingencia/dian",java.util.Map.of("sourceId",source,"incidentId",incident),new TypeReference<ApiResponseEnvelope<ContingencyDocument>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}

    public record CertificateTrustConfiguration(String authority,String rootBase64,String issuerBase64,String rootSha256,String issuerSha256,String onacReference,LocalDate accreditationUntil,String identityOid,String identityPrefix,String identityFormat,java.util.Set<String> revocationHosts){}
    public record CertificateTrustSettings(CertificateTrustConfiguration configuration,long version){}
    public record CertificateTrustSave(CertificateTrustConfiguration configuration,long version,boolean accreditationReviewed){}
    public record CertificateTrustReport(String id,boolean passed,String certificateHash,String issuerNit,long policyVersion,java.time.Instant checkedAt,java.time.Instant validUntil,String authority,List<String> chain,List<String> revocationEvidence,List<String> issues){}
    public record CertificatePreparation(String environment,boolean certificateConfigured,String mode,List<String> pending){}
    public CertificateTrustSettings consultarConfianzaCertificado(String env){return get("/facturacion/certificados/"+encode(env)+"/configuracion",new TypeReference<ApiResponseEnvelope<CertificateTrustSettings>>(){}).data();}
    public CertificateTrustSettings guardarConfianzaCertificado(String env,CertificateTrustSave r){return put("/facturacion/certificados/"+encode(env)+"/configuracion",r,new TypeReference<ApiResponseEnvelope<CertificateTrustSettings>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public CertificateTrustReport verificarCertificadoFiscal(String env){return post("/facturacion/certificados/"+encode(env)+"/validar",new EmptyRequest(),new TypeReference<ApiResponseEnvelope<CertificateTrustReport>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public CertificatePreparation consultarPreparacionCertificado(String env){return get("/facturacion/certificados/"+encode(env)+"/preparacion",new TypeReference<ApiResponseEnvelope<CertificatePreparation>>(){}).data();}
    public FiscalProviderResponse consultarProveedorFiscal() {
        return get("/facturacion/proveedor",new TypeReference<ApiResponseEnvelope<FiscalProviderResponse>>() { }).data();
    }
    public FiscalProviderResponse guardarProveedorFiscal(String provider,long version) {
        return put("/facturacion/proveedor",new SaveFiscalProvider(provider,version),new TypeReference<ApiResponseEnvelope<FiscalProviderResponse>>() { },ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }
    public DianSettingsResponse consultarConfiguracionDian(String environment) {
        return get("/facturacion/dian/configuracion/"+encode(environment),new TypeReference<ApiResponseEnvelope<DianSettingsResponse>>() { }).data();
    }
    public DianSettingsResponse guardarConfiguracionDian(String environment,SaveDianSettings request) {
        return put("/facturacion/dian/configuracion/"+encode(environment),request,new TypeReference<ApiResponseEnvelope<DianSettingsResponse>>() { },ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }
    public DianPreparation prepararBorradorDian(String environment) {
        return get("/facturacion/dian/preparacion/"+encode(environment),new TypeReference<ApiResponseEnvelope<DianPreparation>>() { }).data();
    }
    public DianDraftResult generarBorradorDian(String saleId,DianDraftRequest request) {
        return post("/facturacion/ventas/"+encode(saleId)+"/borrador",request,new TypeReference<ApiResponseEnvelope<DianDraftResult>>() { },ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }
    public List<FiscalDocumentSummary> listarDocumentosFiscales() {
        return get("/facturacion/documentos",new TypeReference<ApiResponseEnvelope<List<FiscalDocumentSummary>>>() { }).data();
    }
    public FiscalDocumentDetail consultarDocumentoFiscal(String id) {
        return get("/facturacion/documentos/"+encode(id),new TypeReference<ApiResponseEnvelope<FiscalDocumentDetail>>() { }).data();
    }
    public FiscalSignatureResult firmarDocumentoLocal(String id) {
        return post("/facturacion/documentos/"+encode(id)+"/firma-local",new EmptyRequest(),new TypeReference<ApiResponseEnvelope<FiscalSignatureResult>>() { },ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }
    public FiscalSignatureValidation validarFirmaLocal(String id) {
        return get("/facturacion/documentos/"+encode(id)+"/firma-local/validacion",new TypeReference<ApiResponseEnvelope<FiscalSignatureValidation>>() { }).data();
    }
    public DianTransportSettings consultarTransporteDian(){return get("/facturacion/dian/transporte/configuracion",new TypeReference<ApiResponseEnvelope<DianTransportSettings>>(){}).data();}
    public DianTransportSettings guardarTransporteDian(String mode,long version){return put("/facturacion/dian/transporte/configuracion",new DianTransportSave(mode,version),new TypeReference<ApiResponseEnvelope<DianTransportSettings>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public List<DianSubmission> listarEnviosDian(String id){return get("/facturacion/dian/transporte/documentos/"+encode(id),new TypeReference<ApiResponseEnvelope<List<DianSubmission>>>(){}).data();}
    public DianSubmission prepararEnvioDian(String id){return post("/facturacion/dian/transporte/documentos/"+encode(id),new EmptyRequest(),new TypeReference<ApiResponseEnvelope<DianSubmission>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public DianSubmission accionEnvioDian(String id,boolean query){return post("/facturacion/dian/transporte/"+encode(id)+(query?"/consultar":"/enviar"),new EmptyRequest(),new TypeReference<ApiResponseEnvelope<DianSubmission>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public DianTransportDetail consultarEnvioDian(String id){return get("/facturacion/dian/transporte/"+encode(id),new TypeReference<ApiResponseEnvelope<DianTransportDetail>>(){}).data();}
    public DianSubmission descartarPaqueteDian(String id){return post("/facturacion/dian/transporte/"+encode(id)+"/descartar",new EmptyRequest(),new TypeReference<ApiResponseEnvelope<DianSubmission>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public byte[] descargarZipDian(String id){
        var builder=HttpRequest.newBuilder().uri(URI.create(baseUrl+"/facturacion/dian/transporte/"+encode(id)+"/zip")).timeout(ELECTRONIC_INVOICE_REQUEST_TIMEOUT).header("Accept","application/zip").GET();applyAuthHeader(builder);
        try{var response=httpClient.send(builder.build(),HttpResponse.BodyHandlers.ofByteArray());if(response.statusCode()!=200)throw new PosApiException("No se pudo descargar el paquete ZIP.");return response.body();}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new PosApiException("Descarga interrumpida.",e);}catch(IOException e){throw new PosApiException("No se pudo descargar el paquete ZIP.",e);}
    }
    public record DianTransportSettings(String mode,long version,String explanation){}
    public record DianTransportSave(String mode,long version){}
    public record DianSubmission(String id,String documentId,String mode,String state,String number,String zipName,String trackId,String message,boolean canSend,boolean canQuery,boolean canCancel,LocalDateTime updatedAt){}
    public record DianReply(String state,String trackId,String code,String message,List<String> errors,String applicationResponse){}
    public record DianExchange(String action,Integer httpStatus,String diagnosis,String responseXml,LocalDateTime createdAt){}
    public record DianTransportDetail(DianSubmission summary,DianReply result,List<DianExchange> exchanges){}
    public FiscalDeliverySettings consultarEntregaFiscal(){return get("/facturacion/entrega/configuracion",new TypeReference<ApiResponseEnvelope<FiscalDeliverySettings>>(){}).data();}
    public FiscalDeliverySettings guardarEntregaFiscal(FiscalDeliverySave request){return put("/facturacion/entrega/configuracion",request,new TypeReference<ApiResponseEnvelope<FiscalDeliverySettings>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public FiscalDeliveryPreparation prepararEntregaFiscal(String id){return get("/facturacion/entrega/documentos/"+encode(id),new TypeReference<ApiResponseEnvelope<FiscalDeliveryPreparation>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public FiscalMail enviarCorreoFiscal(String id,FiscalMailRequest request){return post("/facturacion/entrega/documentos/"+encode(id)+"/correo",request,new TypeReference<ApiResponseEnvelope<FiscalMail>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public byte[] descargarArchivoFiscal(String id,String paper,boolean bundle){if(!List.of("A4","MM80","MM58").contains(paper))throw new IllegalArgumentException("Formato de papel invalido.");var builder=HttpRequest.newBuilder().uri(URI.create(baseUrl+"/facturacion/entrega/documentos/"+encode(id)+(bundle?"/paquete":"/pdf")+"?paper="+paper)).timeout(ELECTRONIC_INVOICE_REQUEST_TIMEOUT).GET();applyAuthHeader(builder);try{var response=httpClient.send(builder.build(),HttpResponse.BodyHandlers.ofByteArray());if(response.statusCode()!=200)throw new PosApiException("No fue posible descargar el archivo fiscal de prueba.");return response.body();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new PosApiException("Descarga interrumpida.",e);}catch(IOException e){throw new PosApiException("No fue posible descargar el archivo.",e);}}
    public record FiscalDeliveryConfiguration(String mode,String host,int port,String security,String username,String from,String senderName,java.util.Set<String> responseCertificateFingerprints){}
    public record FiscalDeliverySettings(FiscalDeliveryConfiguration configuration,long version,boolean passwordConfigured){}
    public record FiscalDeliverySave(FiscalDeliveryConfiguration configuration,long version,String password){@Override public String toString(){return "FiscalDeliverySave[REDACTED]";}}
    public record FiscalMailRequest(String requestId,String recipient,String paper){}
    public record FiscalMail(String id,String recipient,String mode,String state,String message,String bundleHash,LocalDateTime createdAt){}
    public record FiscalResponseSignature(boolean signatureValid,boolean correlated,boolean trusted,String certificateSha256,String responseCode,List<String> issues){}
    public record FiscalResponseVerification(String submissionId,String mode,FiscalResponseSignature signature){}
    public record FiscalDeliveryPreparation(String recipient,String mode,List<FiscalMail> history,List<FiscalResponseVerification> responses,boolean official,String environment,boolean contingency){
        public FiscalDeliveryPreparation(String recipient,String mode,List<FiscalMail> history,List<FiscalResponseVerification> responses){this(recipient,mode,history,responses,false,"PRUEBAS",false);}
    }
    public List<AdjustmentCandidate> buscarFacturasAjuste(String query){return get("/ajustes/facturas?buscar="+encode(query),new TypeReference<ApiResponseEnvelope<List<AdjustmentCandidate>>>(){}).data();}
    public AdjustmentSource consultarOrigenAjuste(String provider,String id){return get("/ajustes/facturas/"+encode(provider)+"/"+encode(id),new TypeReference<ApiResponseEnvelope<AdjustmentSource>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public AdjustmentQuote revisarAjuste(AdjustmentRequest r){return post("/ajustes/revisar",r,new TypeReference<ApiResponseEnvelope<AdjustmentQuote>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public AdjustmentSummary guardarAjuste(AdjustmentRequest r){return post("/ajustes",r,new TypeReference<ApiResponseEnvelope<AdjustmentSummary>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public List<AdjustmentSummary> listarAjustes(){return get("/ajustes",new TypeReference<ApiResponseEnvelope<List<AdjustmentSummary>>>(){}).data();}
    public AdjustmentSummary accionAjuste(String id,String action){if(!List.of("enviar","consultar","descartar").contains(action))throw new IllegalArgumentException("Accion invalida.");return post("/ajustes/"+encode(id)+"/"+action,new EmptyRequest(),new TypeReference<ApiResponseEnvelope<AdjustmentSummary>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public AdjustmentNumbering guardarNumeracionAjuste(String provider,String id,AdjustmentConfigure r){return put("/ajustes/numeracion/"+encode(provider)+"/"+encode(id),r,new TypeReference<ApiResponseEnvelope<AdjustmentNumbering>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public ResultadoFacturaElectronicaResponse consultarIntentoFiscal(String saleId) {
        return post("/ventas/"+encode(saleId)+"/factura-electronica/consultar-intento",new EmptyRequest(),new TypeReference<ApiResponseEnvelope<ResultadoFacturaElectronicaResponse>>() { },ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }
    public ResultadoFacturaElectronicaResponse reintentarFacturaFiscal(String saleId,String customerId) {
        return post("/ventas/"+encode(saleId)+"/factura-electronica/reintentar",new EmitirFacturaElectronicaRequest(customerId),new TypeReference<ApiResponseEnvelope<ResultadoFacturaElectronicaResponse>>() { },ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }
    public VentaRegistradaResponse consultarVentaFiscal(String saleId) {
        String path;
        try { java.util.UUID.fromString(saleId);path="/facturacion/ventas/"+encode(saleId); }
        catch(IllegalArgumentException error) {path="/facturacion/ventas/por-numero?numero="+encode(saleId);}
        return get(path,new TypeReference<ApiResponseEnvelope<VentaRegistradaResponse>>() { }).data();
    }

    public ConfiguracionDataicoResponse guardarConfiguracionDataico(GuardarConfiguracionDataicoRequest request) {
        return put("/configuracion/dataico", request,
                new TypeReference<ApiResponseEnvelope<ConfiguracionDataicoResponse>>() { }, ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }

    public List<FacturaElectronicaListadoResponse> listarFacturasElectronicas(
            String numeracion, String factura, LocalDate fechaInicial, LocalDate fechaFinal,
            String cliente, String estadoDian, String estadoCliente, String estadoCorreo
    ) {
        List<String> parameters = new ArrayList<>();
        addQueryParameter(parameters, "numeracion", numeracion);
        addQueryParameter(parameters, "factura", factura);
        if (fechaInicial != null) addQueryParameter(parameters, "fechaInicial", fechaInicial.toString());
        if (fechaFinal != null) addQueryParameter(parameters, "fechaFinal", fechaFinal.toString());
        addQueryParameter(parameters, "cliente", cliente);
        addQueryParameter(parameters, "estadoDian", estadoDian);
        addQueryParameter(parameters, "estadoCliente", estadoCliente);
        addQueryParameter(parameters, "estadoCorreo", estadoCorreo);
        String path = "/ventas/facturas-electronicas" + (parameters.isEmpty() ? "" : "?" + String.join("&", parameters));
        return get(path, new TypeReference<ApiResponseEnvelope<List<FacturaElectronicaListadoResponse>>>() {
        }).data();
    }

    public FacturaElectronicaListadoResponse enviarFacturaDian(String facturaId) {
        return post("/ventas/facturas-electronicas/" + encode(facturaId) + "/dian", new EmptyRequest(),
                new TypeReference<ApiResponseEnvelope<FacturaElectronicaListadoResponse>>() { },
                ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }

    public FacturaElectronicaListadoResponse enviarCorreoFactura(String facturaId, String email) {
        return post("/ventas/facturas-electronicas/" + encode(facturaId) + "/correo",
                new EnviarCorreoFacturaRequest(email),
                new TypeReference<ApiResponseEnvelope<FacturaElectronicaListadoResponse>>() { },
                ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();
    }

    public List<SeparadoListadoResponse> listarSeparados(String estado, String articulo) {
        StringBuilder path = new StringBuilder("/separados");
        boolean hasQuery = false;
        if (estado != null && !estado.isBlank()) {
            path.append(hasQuery ? "&" : "?").append("estado=").append(encode(estado));
            hasQuery = true;
        }
        if (articulo != null && !articulo.isBlank()) {
            path.append(hasQuery ? "&" : "?").append("articulo=").append(encode(articulo.trim()));
        }
        return get(path.toString(), new TypeReference<ApiResponseEnvelope<List<SeparadoListadoResponse>>>() {
        }).data();
    }

    public SeparadoDetalleResponse consultarSeparado(String separadoId) {
        return get("/separados/" + encode(separadoId), new TypeReference<ApiResponseEnvelope<SeparadoDetalleResponse>>() {
        }).data();
    }

    public SeparadoDetalleResponse registrarSeparado(RegistrarSeparadoRequest request) {
        return post("/separados", request, new TypeReference<ApiResponseEnvelope<SeparadoDetalleResponse>>() {
        }).data();
    }

    public SeparadoDetalleResponse registrarAbonoSeparado(String separadoId, RegistrarAbonoSeparadoRequest request) {
        return post(
                "/separados/" + encode(separadoId) + "/abonos",
                request,
                new TypeReference<ApiResponseEnvelope<SeparadoDetalleResponse>>() {
                }
        ).data();
    }

    public List<ProveedorResponse> listarProveedores() {
        return get("/proveedores", new TypeReference<ApiResponseEnvelope<List<ProveedorResponse>>>() {
        }).data();
    }

    public ProveedorResponse registrarProveedor(RegistrarProveedorRequest request) {
        return post("/proveedores", request, new TypeReference<ApiResponseEnvelope<ProveedorResponse>>() {
        }).data();
    }

    public ProveedorResponse actualizarProveedor(String proveedorId, ActualizarProveedorRequest request) {
        return put(
                "/proveedores/" + encode(proveedorId),
                request,
                new TypeReference<ApiResponseEnvelope<ProveedorResponse>>() {
                }
        ).data();
    }

    public ClienteElectronicoResponse registrarClienteElectronico(RegistrarClienteElectronicoRequest request) {
        return post("/clientes-electronicos", request, new TypeReference<ApiResponseEnvelope<ClienteElectronicoResponse>>() {
        }).data();
    }

    public ClienteElectronicoResponse actualizarClienteElectronico(String clienteId, RegistrarClienteElectronicoRequest request) {
        return put(
                "/clientes-electronicos/" + encode(clienteId),
                request,
                new TypeReference<ApiResponseEnvelope<ClienteElectronicoResponse>>() {
                }
        ).data();
    }

    public List<ClienteElectronicoResponse> buscarClientesElectronicos(String termino) {
        return get("/clientes-electronicos?q=" + encode(termino), new TypeReference<ApiResponseEnvelope<List<ClienteElectronicoResponse>>>() {
        }).data();
    }

    public ClienteElectronicoResponse buscarConsumidorFinal() {
        return buscarClientesElectronicos("222222222222").stream()
                .filter(cliente -> "222222222222".equals(cliente.identificacion())
                        && "CC".equalsIgnoreCase(cliente.tipoIdentificacion())
                        && cliente.id() != null && !cliente.id().isBlank())
                .findFirst()
                .orElseThrow(() -> new PosApiException("El cliente Consumidor final no está disponible."));
    }

    public ConsultaDianResponse consultarClienteEnDian(String tipoIdentificacion, String identificacion) {
        return get(
                "/clientes-electronicos/consulta-dian?tipoIdentificacion=" + encode(tipoIdentificacion)
                        + "&identificacion=" + encode(identificacion),
                new TypeReference<ApiResponseEnvelope<ConsultaDianResponse>>() {
                }
        ).data();
    }

    public ConsultaDianResponse consultarClienteEnDian(String identificacion) {
        return get(
                "/clientes-electronicos/consulta-dian?identificacion=" + encode(identificacion),
                new TypeReference<ApiResponseEnvelope<ConsultaDianResponse>>() {
                }
        ).data();
    }

    public List<FacturaProveedorListadoResponse> listarFacturas(String proveedorId, String estado) {
        StringBuilder path = new StringBuilder("/facturas-proveedor");
        boolean hasQuery = false;
        if (proveedorId != null && !proveedorId.isBlank()) {
            path.append(hasQuery ? "&" : "?").append("proveedorId=").append(encode(proveedorId));
            hasQuery = true;
        }
        if (estado != null && !estado.isBlank()) {
            path.append(hasQuery ? "&" : "?").append("estado=").append(encode(estado));
        }
        return get(path.toString(), new TypeReference<ApiResponseEnvelope<List<FacturaProveedorListadoResponse>>>() {
        }).data();
    }

    public FacturaProveedorDetalleResponse consultarFacturaProveedor(String facturaId) {
        return get(
                "/facturas-proveedor/" + encode(facturaId),
                new TypeReference<ApiResponseEnvelope<FacturaProveedorDetalleResponse>>() {
                }
        ).data();
    }

    public FacturaProveedorDetalleResponse registrarFacturaProveedor(
            RegistrarFacturaProveedorRequest request,
            List<Path> imagenes
    ) {
        if (imagenes == null || imagenes.isEmpty()) {
            return post("/facturas-proveedor", request, new TypeReference<ApiResponseEnvelope<FacturaProveedorDetalleResponse>>() {
            }).data();
        }
        return postMultipart(
                "/facturas-proveedor",
                "factura",
                request,
                "imagenes",
                imagenes,
                new TypeReference<ApiResponseEnvelope<FacturaProveedorDetalleResponse>>() {
                }
        ).data();
    }

    public FacturaProveedorDetalleResponse actualizarFacturaProveedor(
            String facturaId,
            ActualizarFacturaProveedorRequest request
    ) {
        return put(
                "/facturas-proveedor/" + encode(facturaId),
                request,
                new TypeReference<ApiResponseEnvelope<FacturaProveedorDetalleResponse>>() {
                }
        ).data();
    }

    public FacturaProveedorDetalleResponse registrarAbonoFactura(
            String facturaId,
            RegistrarPagoFacturaRequest request,
            List<Path> soportes
    ) {
        String path = "/facturas-proveedor/" + encode(facturaId) + "/abonos";
        if (soportes == null || soportes.isEmpty()) {
            return post(path, request, new TypeReference<ApiResponseEnvelope<FacturaProveedorDetalleResponse>>() {
            }).data();
        }
        return postMultipart(
                path,
                "abono",
                request,
                "soportes",
                soportes,
                new TypeReference<ApiResponseEnvelope<FacturaProveedorDetalleResponse>>() {
                }
        ).data();
    }

    public SystemStatusResponse consultarEstadoSistema() {
        return get("/system/ping", new TypeReference<ApiResponseEnvelope<SystemStatusResponse>>() {
        }).data();
    }

    public ResumenCierreDiarioResponse consultarResumenCierre(LocalDate fecha) {
        String path = "/cierres/resumen?fecha=" + encode(fecha.toString());
        return get(path, new TypeReference<ApiResponseEnvelope<ResumenCierreDiarioResponse>>() {
        }).data();
    }

    public ResumenCierreDiarioResponse registrarCierre(RegistrarCierreRequest request) {
        return post("/cierres", request, new TypeReference<ApiResponseEnvelope<ResumenCierreDiarioResponse>>() {
        }).data();
    }

    public List<CierreDiarioListadoResponse> listarCierres(LocalDate fechaInicial, LocalDate fechaFinal) {
        String path = "/cierres?fechaInicial=" + encode(fechaInicial.toString())
                + "&fechaFinal=" + encode(fechaFinal.toString());
        return get(path, new TypeReference<ApiResponseEnvelope<List<CierreDiarioListadoResponse>>>() {
        }).data();
    }

    public List<MovimientoVentaResponse> listarMovimientos(LocalDate fechaInicial, LocalDate fechaFinal) {
        String path = "/ventas/movimientos?fechaInicial=" + encode(fechaInicial.toString())
                + "&fechaFinal=" + encode(fechaFinal.toString());
        return get(path, new TypeReference<ApiResponseEnvelope<List<MovimientoVentaResponse>>>() {
        }).data();
    }

    public String baseUrl() {
        return baseUrl;
    }

    private <T> ApiResponseEnvelope<T> get(String path, TypeReference<ApiResponseEnvelope<T>> typeReference) {
        return get(path,typeReference,API_REQUEST_TIMEOUT);
    }
    private <T> ApiResponseEnvelope<T> get(String path, TypeReference<ApiResponseEnvelope<T>> typeReference,Duration timeout) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(timeout)
                .GET()
                .header("Accept", "application/json");
        applyAuthHeader(builder);
        HttpRequest request = builder.build();
        return execute(request, typeReference);
    }

    private <T> ApiResponseEnvelope<T> post(
            String path,
            Object body,
            TypeReference<ApiResponseEnvelope<T>> typeReference
    ) {
        return post(path, body, typeReference, API_REQUEST_TIMEOUT);
    }

    private <T> ApiResponseEnvelope<T> post(
            String path,
            Object body,
            TypeReference<ApiResponseEnvelope<T>> typeReference,
            Duration requestTimeout
    ) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json");
            applyAuthHeader(builder);
            HttpRequest request = builder
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
            return execute(request, typeReference);
        } catch (IOException exception) {
            throw new PosApiException("No fue posible serializar la solicitud hacia la API.", exception);
        }
    }

    private <T> ApiResponseEnvelope<T> put(
            String path,
            Object body,
            TypeReference<ApiResponseEnvelope<T>> typeReference
    ) {
        return put(path, body, typeReference, API_REQUEST_TIMEOUT);
    }

    private <T> ApiResponseEnvelope<T> put(String path, Object body,
            TypeReference<ApiResponseEnvelope<T>> typeReference, Duration requestTimeout) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json");
            applyAuthHeader(builder);
            HttpRequest request = builder
                    .PUT(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
            return execute(request, typeReference);
        } catch (IOException exception) {
            throw new PosApiException("No fue posible serializar la solicitud hacia la API.", exception);
        }
    }

    private <T> ApiResponseEnvelope<T> postMultipart(
            String path,
            String jsonPartName,
            Object jsonBody,
            String filePartName,
            List<Path> files,
            TypeReference<ApiResponseEnvelope<T>> typeReference
    ) {
        String boundary = "----POSDesktopBoundary" + System.nanoTime();
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .timeout(API_REQUEST_TIMEOUT)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .header("Accept", "application/json");
            applyAuthHeader(builder);
            HttpRequest request = builder
                    .POST(HttpRequest.BodyPublishers.ofByteArrays(buildMultipartPayload(
                            boundary,
                            jsonPartName,
                            jsonBody,
                            filePartName,
                            files
                    )))
                    .build();
            return execute(request, typeReference);
        } catch (IOException exception) {
            throw new PosApiException("No fue posible construir la solicitud multipart hacia la API.", exception);
        }
    }

    private void applyAuthHeader(HttpRequest.Builder builder) {
        if (authToken != null && !authToken.isBlank()) {
            builder.header(AUTH_HEADER, authToken);
        }
    }

    private void addQueryParameter(List<String> parameters, String key, String value) {
        if (value != null && !value.isBlank() && !"TODOS".equalsIgnoreCase(value) && !"TODAS".equalsIgnoreCase(value)) {
            parameters.add(key + "=" + encode(value));
        }
    }

    private <T> ApiResponseEnvelope<T> execute(
            HttpRequest request,
            TypeReference<ApiResponseEnvelope<T>> typeReference
    ) {
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return objectMapper.readValue(response.body(), typeReference);
            }

            try {
                ApiErrorResponse error = objectMapper.readValue(response.body(), ApiErrorResponse.class);
                String details = error.details() == null || error.details().isEmpty()
                        ? error.message()
                        : String.join(" | ", error.details());
                throw new PosApiException(details);
            } catch (IOException ignored) {
                throw new PosApiException("La API respondio con estado " + response.statusCode() + ".");
            }
        } catch (ConnectException exception) {
            throw new PosApiException("No fue posible conectar con la API en " + baseUrl + ".", exception);
        } catch (HttpTimeoutException exception) {
            throw new PosApiException("La API no respondio a tiempo. Verifica si el servicio esta encendido.", exception);
        } catch (IOException exception) {
            throw new PosApiException("No fue posible leer la respuesta de la API.", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new PosApiException("La llamada a la API fue interrumpida.", exception);
        }
    }

    private String quitarSlashFinal(String valor) {
        if (valor.endsWith("/")) {
            return valor.substring(0, valor.length() - 1);
        }
        return valor;
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private Iterable<byte[]> buildMultipartPayload(
            String boundary,
            String jsonPartName,
            Object jsonBody,
            String filePartName,
            List<Path> files
    ) throws IOException {
        List<byte[]> payload = new ArrayList<>();
        String separator = "--" + boundary + "\r\n";
        String lineBreak = "\r\n";

        payload.add(separator.getBytes(StandardCharsets.UTF_8));
        payload.add(("Content-Disposition: form-data; name=\"" + jsonPartName + "\"" + lineBreak).getBytes(StandardCharsets.UTF_8));
        payload.add(("Content-Type: application/json; charset=UTF-8" + lineBreak + lineBreak).getBytes(StandardCharsets.UTF_8));
        payload.add(objectMapper.writeValueAsBytes(jsonBody));
        payload.add(lineBreak.getBytes(StandardCharsets.UTF_8));

        for (Path file : files) {
            if (file == null) {
                continue;
            }
            payload.add(separator.getBytes(StandardCharsets.UTF_8));
            payload.add((
                    "Content-Disposition: form-data; name=\"" + filePartName + "\"; filename=\"" + file.getFileName() + "\"" + lineBreak
            ).getBytes(StandardCharsets.UTF_8));
            payload.add(("Content-Type: " + detectContentType(file) + lineBreak + lineBreak).getBytes(StandardCharsets.UTF_8));
            payload.add(Files.readAllBytes(file));
            payload.add(lineBreak.getBytes(StandardCharsets.UTF_8));
        }

        payload.add(("--" + boundary + "--" + lineBreak).getBytes(StandardCharsets.UTF_8));
        return payload;
    }

    private String detectContentType(Path file) throws IOException {
        String detected = Files.probeContentType(file);
        if (detected != null && !detected.isBlank()) {
            return detected;
        }
        String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (fileName.endsWith(".jpg") || fileName.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (fileName.endsWith(".png")) {
            return "image/png";
        }
        if (fileName.endsWith(".webp")) {
            return "image/webp";
        }
        if (fileName.endsWith(".pdf")) {
            return "application/pdf";
        }
        return "application/octet-stream";
    }

    public record ApiResponseEnvelope<T>(
            boolean success,
            String message,
            String path,
            OffsetDateTime timestamp,
            T data
    ) {
    }

    public record ApiErrorResponse(
            boolean success,
            String message,
            String path,
            OffsetDateTime timestamp,
            List<String> details
    ) {
    }

    public record EmptyRequest() {
    }

    public record LoginRequest(
            String username,
            String password
    ) {
    }

    public record AuthSessionResponse(
            String token,
            LocalDateTime expiraEn,
            String usuarioId,
            String username,
            String nombreCompleto,
            List<String> roles,
            List<String> permisos
    ) {
    }

    public record RegistrarVentaRequest(
            List<RegistrarDetalleVentaRequest> detalles,
            BigDecimal montoRecibido,
            String observacion,
            String medioPago
    ) {
    }

    public record RegistrarDetalleVentaRequest(String descripcion, BigDecimal cantidad, BigDecimal valorUnitario,
            List<com.posdesktop.pos.invoicing.domain.FiscalInvoice.Tax> tributos) {
        public RegistrarDetalleVentaRequest(String descripcion,BigDecimal cantidad,BigDecimal valorUnitario){this(descripcion,cantidad,valorUnitario,null);}
    }

    public record DetalleVentaResponse(
            String id,
            int orden,
            String descripcion,
            BigDecimal cantidad,
            BigDecimal valorUnitario,
            BigDecimal subtotal,
            BigDecimal total,
            List<com.posdesktop.pos.invoicing.domain.FiscalInvoice.Tax> tributos,
            BigDecimal impuesto
    ) {
        public DetalleVentaResponse(String id,int orden,String descripcion,BigDecimal cantidad,BigDecimal valorUnitario,BigDecimal subtotal,BigDecimal total){this(id,orden,descripcion,cantidad,valorUnitario,subtotal,total,List.of(),BigDecimal.ZERO);}
    }

    public record VentaRegistradaResponse(
            String id,
            String numeroVenta,
            LocalDateTime fechaVenta,
            BigDecimal subtotal,
            BigDecimal total,
            BigDecimal montoRecibido,
            BigDecimal cambioEntregado,
            int cantidadDetalles,
            List<DetalleVentaResponse> detalles
    ) {
    }

    public record RegistrarSeparadoRequest(
            String cliente,
            String telefonoCliente,
            String descripcionArticulos,
            BigDecimal valorTotal,
            BigDecimal abonoInicial,
            String observacion,
            String medioPago
    ) {
    }

    public record RegistrarAbonoSeparadoRequest(
            BigDecimal valorAbono,
            String observacion,
            String medioPago
    ) {
    }

    public record RegistrarProveedorRequest(
            String nit,
            String nombre,
            String telefono,
            String correo,
            String direccion,
            String observacion
    ) {
    }

    public record ActualizarProveedorRequest(
            String nit,
            String nombre,
            String telefono,
            String correo,
            String direccion,
            String observacion
    ) {
    }

    public record ProveedorResponse(
            String id,
            String nit,
            String nombre,
            String telefono,
            String correo,
            String direccion,
            String observacion,
            boolean activo,
            BigDecimal saldoPendienteTotal,
            int cantidadFacturas
    ) {
    }

    public record RegistrarClienteElectronicoRequest(
            String tipoIdentificacion,
            String tipoPersona,
            String identificacion,
            String digitoVerificacion,
            String razonSocial,
            String primerNombre,
            String segundoNombre,
            String primerApellido,
            String segundoApellido,
            String email,
            String telefono,
            String direccion,
            String ciudadCodigoDane,
            String departamentoCodigoDane,
            String paisCodigo, String responsabilidadesFiscales, String regimenTributario
) {
    public RegistrarClienteElectronicoRequest(String tipoIdentificacion, String tipoPersona, String identificacion, String digitoVerificacion, String razonSocial, String primerNombre, String segundoNombre, String primerApellido, String segundoApellido, String email, String telefono, String direccion, String ciudadCodigoDane, String departamentoCodigoDane, String paisCodigo) { this(tipoIdentificacion,tipoPersona,identificacion,digitoVerificacion,razonSocial,primerNombre,segundoNombre,primerApellido,segundoApellido,email,telefono,direccion,ciudadCodigoDane,departamentoCodigoDane,paisCodigo,null,null); }

    }

    public record EmitirFacturaElectronicaRequest(String clienteId) {
    }

    public record FiscalProviderResponse(String provider,long version,boolean directEmissionEnabled) { }
    public record SaveFiscalProvider(String provider,long version) { }
    public record DianAddress(String street,String cityCode,String cityName,String departmentCode,String departmentName,String countryCode) { }
    public record DianParty(String identificationType,String identification,String checkDigit,String name,String email,String taxResponsibilities,String taxSchemeId,String taxSchemeName,DianAddress address) {
        public DianParty(String identificationType,String identification,String checkDigit,String name,String taxResponsibilities,String taxSchemeId,String taxSchemeName,DianAddress address) {
            this(identificationType,identification,checkDigit,name,null,taxResponsibilities,taxSchemeId,taxSchemeName,address);
        }
    }
    public record DianNumbering(String prefix,String resolution,LocalDate validFrom,LocalDate validUntil,long rangeFrom,long rangeUntil) { }
    public record DianConfiguration(String softwareName,String softwareId,String testSetId,String providerNit,String providerDv,DianParty issuer,String issuerOrganization,DianNumbering numbering,long previewNumber) { }
    public record DianSettingsResponse(String environment,long version,DianConfiguration configuration,boolean technicalKeyConfigured,boolean softwarePinConfigured,boolean certificateConfigured) { }
    public record SaveDianSettings(long version,DianConfiguration configuration,String technicalKey,String softwarePin,String certificateBase64,String certificatePassword) {
        @Override public String toString() { return "SaveDianSettings[secrets=REDACTED]"; }
    }
    public record DianPreparation(String environment,long configurationVersion,String prefix,long previewNumber,LocalDate validFrom,LocalDate validUntil,String issuerName,boolean secretsConfigured) { }
    public record DianTax(String treatment,String schemeId,String schemeName,BigDecimal percent,Object perUnit) { }
    public record DianLineClassification(int order,String unitCode,List<DianTax> taxes) { }
    public record DianDraftRequest(String customerId,String environment,long configurationVersion,long number,String customerResponsibilities,String customerTaxScheme,
            String paymentForm,String paymentMeans,LocalDate dueDate,List<DianLineClassification> lines,List<Object> adjustments,List<Object> withholdings) { }
    public record DianDraftResult(String id,String number,String state,String xml,String cufe,String hash,boolean readyToTransmit) { }
    public record DianSequence(boolean configured,long next,long version,String prefix,String resolution,long from,long until,String context) { }
    public record SaveDianSequence(long next,long version,String context) { }
    public record ReserveDian(String customerId,String environment,long configurationVersion) { }
    public DianSequence consultarNumeracionDian(String environment){return get("/facturacion/dian/numeracion/"+encode(environment),new TypeReference<ApiResponseEnvelope<DianSequence>>(){}).data();}
    public DianSequence guardarNumeracionDian(String environment,long next,long version,String context){return put("/facturacion/dian/numeracion/"+encode(environment),new SaveDianSequence(next,version,context),new TypeReference<ApiResponseEnvelope<DianSequence>>(){}).data();}
    public DianDraftResult reservarFacturaDian(String sale,String customer,String environment,long version){return post("/facturacion/ventas/"+encode(sale)+"/reservar-dian",new ReserveDian(customer,environment,version),new TypeReference<ApiResponseEnvelope<DianDraftResult>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public DianDraftResult corregirFacturaDian(String sale,String customer,long version){return post("/facturacion/ventas/"+encode(sale)+"/corregir-dian",new ReserveDian(customer,"PRODUCCION",version),new TypeReference<ApiResponseEnvelope<DianDraftResult>>(){},ELECTRONIC_INVOICE_REQUEST_TIMEOUT).data();}
    public record FiscalDocumentSummary(String id,String saleId,String customerId,String provider,String purpose,String environment,String number,String customer,BigDecimal total,String state,LocalDateTime createdAt) { }
    public record FiscalEvent(String type,String detail,LocalDateTime createdAt) { }
    public record FiscalDocumentDetail(FiscalDocumentSummary summary,String format,String snapshot,String xml,String hash,List<FiscalEvent> events) { }
    public record FiscalSignatureResult(String id,String number,String state,boolean signatureValid,boolean trustVerified,boolean readyToTransmit) { }
    public record FiscalSignatureValidation(boolean valid,boolean trustVerified,boolean readyToTransmit,String certificateSha256,List<String> issues) { }
    public record AdjustmentCandidate(String id,String provider,String number,String customer,String environment,BigDecimal total){@Override public String toString(){return number+" · "+customer+" · "+("DATAICO".equals(provider)?"Dataico":"DIAN prueba");}}
    public record AdjustmentLine(int order,String description,BigDecimal originalQuantity,BigDecimal available,BigDecimal unitPrice,String taxes) { }
    public record AdjustmentSource(String id,String provider,String environment,String number,String customer,String sourceHash,BigDecimal total,List<AdjustmentLine> lines,AdjustmentNumbering numbering) { }
    public record AdjustmentNumbering(boolean configured,long version,String creditPrefix,long creditNext,String debitPrefix,long debitNext) { }
    public record AdjustmentConfigure(long version,String creditPrefix,long creditNext,String debitPrefix,long debitNext) { }
    public record AdjustmentSelection(int order,BigDecimal quantity,BigDecimal unitIncrease) { }
    public record AdjustmentRequest(String requestId,String provider,String sourceId,String sourceHash,String kind,String observation,List<AdjustmentSelection> lines) { }
    public record AdjustmentPlan(String kind,List<Object> allocations,BigDecimal net,BigDecimal tax,BigDecimal total) { }
    public record AdjustmentQuote(String number,AdjustmentPlan plan) { }
    public record AdjustmentSummary(String id,String documentId,String sourceNumber,String number,String provider,String environment,String kind,String state,BigDecimal total,LocalDateTime createdAt,String dianStatus,String pdfUrl,String message) { }

    public record ConfiguracionDataicoResponse(
            String prefijo, String resolucion, Long siguienteNumero, String ambiente, boolean flexible,
            Long version, String accountId, boolean proveedorHabilitado, boolean tokenConfigurado,
            String baseUrl, int connectTimeoutSeconds, int readTimeoutSeconds
    ) { }

    public record GuardarConfiguracionDataicoRequest(
            String prefijo, String resolucion, Long siguienteNumero, String ambiente, Boolean flexible,
            Long version, Long siguienteNumeroActual, String token, String accountId, Boolean proveedorHabilitado,
            String baseUrl, Integer connectTimeoutSeconds, Integer readTimeoutSeconds
    ) {
        @Override public String toString() { return "GuardarConfiguracionDataicoRequest[prefijo=" + prefijo + ", token=***]"; }
    }

    public record EnviarCorreoFacturaRequest(String email) { }

    public record ResultadoFacturaElectronicaResponse(
            String identificadorExterno,
            String numero,
            String estadoDian,
            String cufe,
            String qrCode,
            String mensaje,
            String pdfUrl
    ) {
    }

    public record FacturaElectronicaListadoResponse(
            String id, LocalDateTime fechaEmision, String numeracion, String numeroFactura,
            String clienteNombre, String clienteIdentificacion, BigDecimal impuestoTotal, BigDecimal retencionTotal,
            BigDecimal total, String estadoDian, String estadoCliente, String estadoCorreo,
            String mensajeDian, String mensajeCorreo, String pdfUrl, String clienteEmail
    ) {
        public boolean dianAceptada() {
            return estadoDian != null && "DIAN_ACEPTADO".equalsIgnoreCase(estadoDian.trim());
        }

        public boolean correoEnviado() {
            return estadoCorreo != null && ("ENVIADO".equalsIgnoreCase(estadoCorreo.trim())
                    || "CORREO_ENVIADO".equalsIgnoreCase(estadoCorreo.trim()));
        }
    }

    public record ClienteElectronicoResponse(
            String id,
            String tipoIdentificacion,
            String tipoPersona,
            String identificacion,
            String digitoVerificacion,
            String razonSocial,
            String primerNombre,
            String segundoNombre,
            String primerApellido,
            String segundoApellido,
            String email,
            String telefono,
            String direccion,
            String ciudadCodigoDane,
            String departamentoCodigoDane,
            String paisCodigo, String responsabilidadesFiscales, String regimenTributario
) {
    public ClienteElectronicoResponse(String id, String tipoIdentificacion, String tipoPersona, String identificacion, String digitoVerificacion, String razonSocial, String primerNombre, String segundoNombre, String primerApellido, String segundoApellido, String email, String telefono, String direccion, String ciudadCodigoDane, String departamentoCodigoDane, String paisCodigo) { this(id,tipoIdentificacion,tipoPersona,identificacion,digitoVerificacion,razonSocial,primerNombre,segundoNombre,primerApellido,segundoApellido,email,telefono,direccion,ciudadCodigoDane,departamentoCodigoDane,paisCodigo,null,null); }

        public String nombreFactura() {
            return razonSocial;
        }
    }

    public record ConsultaDianResponse(
            String tipoPersona,
            String tipoIdentificacion,
            String identificacion,
            String digitoVerificacion,
            String razonSocial,
            String primerNombre,
            String segundoNombre,
            String primerApellido,
            String segundoApellido,
            String email,
            String telefono,
            String direccion,
            String ciudadCodigoDane,
            String departamentoCodigoDane,
            String paisCodigo
    ) {
    }

    public record RegistrarFacturaProveedorRequest(
            String proveedorId,
            String numeroFactura,
            LocalDate fechaEmision,
            LocalDate fechaVencimiento,
            BigDecimal valorTotal,
            BigDecimal saldoInicial,
            String observacion
    ) {
    }

    public record ActualizarFacturaProveedorRequest(
            String numeroFactura,
            LocalDate fechaEmision,
            LocalDate fechaVencimiento,
            BigDecimal valorTotal,
            String observacion
    ) {
    }

    public record ProveedorFacturaResponse(
            String id,
            String nit,
            String nombre,
            String telefono,
            String correo
    ) {
    }

    public record DocumentoSoporteResponse(
            String id,
            String entidadOrigen,
            String entidadOrigenId,
            String tipoDocumento,
            String nombreArchivo,
            String contentType,
            Long tamanioBytes,
            String rutaArchivo,
            String rutaRelativa,
            List<String> carpetas,
            String checksum,
            String observacion,
            LocalDateTime cargadoEn
    ) {
    }

    public record PagoFacturaResponse(
            String id,
            LocalDate fechaPago,
            BigDecimal montoPago,
            String metodoPago,
            String referenciaPago,
            String observacion,
            BigDecimal saldoRestante,
            List<DocumentoSoporteResponse> soportes
    ) {
    }

    public record FacturaProveedorListadoResponse(
            String id,
            String proveedorId,
            String proveedorNombre,
            String proveedorNit,
            String numeroFactura,
            LocalDate fechaEmision,
            LocalDate fechaVencimiento,
            String estado,
            BigDecimal montoTotal,
            BigDecimal montoPagado,
            BigDecimal saldoPendiente,
            String observacion
    ) {
    }

    public record FacturaProveedorDetalleResponse(
            String id,
            ProveedorFacturaResponse proveedor,
            String numeroFactura,
            LocalDate fechaEmision,
            LocalDate fechaVencimiento,
            String estado,
            BigDecimal montoTotal,
            BigDecimal montoPagado,
            BigDecimal saldoPendiente,
            String observacion,
            List<DocumentoSoporteResponse> soportesFactura,
            List<PagoFacturaResponse> abonos
    ) {
    }

    public record RegistrarPagoFacturaRequest(
            LocalDate fechaPago,
            BigDecimal valorAbono,
            String metodoPago,
            String referenciaPago,
            String observacion
    ) {
    }

    public record AbonoSeparadoResponse(
            String id,
            Integer numeroAbono,
            LocalDateTime fechaAbono,
            BigDecimal montoAbono,
            boolean abonoInicial,
            String numeroVenta,
            String observacion,
            String responsableUsuario,
            String medioPago
    ) {
    }

    public record SeparadoListadoResponse(
            String id,
            String numeroSeparado,
            String cliente,
            String descripcionArticulos,
            String estado,
            BigDecimal valorTotal,
            BigDecimal totalAbonado,
            BigDecimal saldoPendiente,
            LocalDate fechaSeparacion,
            String responsableUsuario
    ) {
    }

    public record SeparadoDetalleResponse(
            String id,
            String numeroSeparado,
            String cliente,
            String telefonoCliente,
            String descripcionArticulos,
            String estado,
            BigDecimal valorTotal,
            BigDecimal montoMinimoInicial,
            BigDecimal totalAbonado,
            BigDecimal saldoPendiente,
            LocalDate fechaSeparacion,
            LocalDate fechaEntrega,
            String observacion,
            List<AbonoSeparadoResponse> abonos
    ) {
    }

    public record RegistrarCierreRequest(
            LocalDate fechaOperacion,
            BigDecimal base,
            BigDecimal trabajadoras,
            BigDecimal ahorro,
            String observacion
    ) {
    }

    public record ResumenCierreDiarioResponse(
            LocalDate fechaOperacion,
            int cantidadVentas,
            BigDecimal subtotalVentas,
            BigDecimal totalVentas,
            BigDecimal montoRecibido,
            BigDecimal cambioEntregado,
            BigDecimal montoNetoCaja,
            BigDecimal baseCaja,
            BigDecimal trabajadoras,
            BigDecimal ahorro,
            BigDecimal totalFinal,
            boolean cierreGuardado,
            String estado,
            String observacion
    ) {
    }

    public record CierreDiarioListadoResponse(
            String id,
            LocalDate fechaOperacion,
            LocalDateTime fechaHoraCierre,
            int cantidadVentas,
            BigDecimal totalVentas,
            BigDecimal montoNetoCaja,
            BigDecimal baseCaja,
            BigDecimal trabajadoras,
            BigDecimal ahorro,
            BigDecimal totalFinal,
            String estado,
            String responsableUsuario
    ) {
    }

    public record MovimientoVentaResponse(
            String id,
            String numeroVenta,
            String origen,
            BigDecimal total,
            BigDecimal montoRecibido,
            BigDecimal cambioEntregado,
            LocalDateTime fechaVenta,
            String medioPago
    ) {
    }

    public record SystemStatusResponse(
            String application,
            String version,
            String environment,
            boolean desktopMockEnabled,
            List<ModuleStatusResponse> modules
    ) {
    }

    public record ModuleStatusResponse(
            String code,
            String name,
            String basePath,
            String stage,
            String summary
    ) {
    }

    public static final class PosApiException extends RuntimeException {

        public PosApiException(String message) {
            super(message);
        }

        public PosApiException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
