package com.posdesktop.pos.facturacion.electronica.fiscal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.posdesktop.pos.facturacion.electronica.application.FacturacionElectronicaService;
import com.posdesktop.pos.facturacion.electronica.config.*;
import com.posdesktop.pos.facturacion.electronica.domain.*;
import com.posdesktop.pos.facturacion.electronica.infraestructura.dataico.DataicoApiException;
import com.posdesktop.pos.facturacion.electronica.integration.SaleFiscalSnapshotMapper;
import com.posdesktop.pos.facturacion.electronica.adjustments.*;
import com.posdesktop.pos.facturacion.electronica.dian.transport.*;
import com.posdesktop.pos.facturacion.electronica.delivery.*;
import com.posdesktop.pos.facturacion.electronica.contingency.*;
import com.posdesktop.pos.facturacion.electronica.workflow.*;
import com.posdesktop.pos.facturacion.electronica.certificates.*;
import com.posdesktop.pos.invoicing.domain.AdjustmentCalculator;
import com.posdesktop.pos.invoicing.domain.AdjustmentKind;
import com.posdesktop.pos.invoicing.domain.FiscalInvoice;
import com.posdesktop.pos.invoicing.infrastructure.xml.DianInvoiceDraftGenerator;
import com.posdesktop.pos.repositorio.relacional.*;
import com.posdesktop.pos.ventas.service.FacturacionVentaService;
import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.client.*;
import org.springframework.http.*;

/** PostgreSQL real y desechable: nunca admite URL de la base de trabajo o de produccion. */
@EnabledIfSystemProperty(named="pos.fiscal.test.url",matches="jdbc:postgresql://127\\.0\\.0\\.1:(55439|55445)/posdesktop_fiscal_test")
class FiscalPersistenceTest {
    @TempDir static Path keys;
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static FacturacionElectronicaService remote;
    private static final UUID LEGACY_SALE=UUID.fromString("aaaaaaaa-1111-4111-8111-111111111111");
    @BeforeAll static void start() {
        DataSource ds=source(); jdbc=new JdbcTemplate(ds);
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("24").load().migrate();
        jdbc.update("INSERT INTO ventas(id,numero_venta,fecha_venta,estado,origen,total) VALUES (?,'VTA-LEGACY-FISCAL','2026-10-29 10:00:00','REGISTRADA','MANUAL',100) ON CONFLICT DO NOTHING",LEGACY_SALE);
        jdbc.update("INSERT INTO facturas_electronicas(venta_id,fecha_emision,numero_factura,cliente_nombre,cliente_identificacion,total,estado_dian,estado_cliente,estado_correo,identificador_dataico) VALUES (?,'2026-10-29 10:00:00','LEGACY1','CLIENTE HISTORICO','1234',100,'DIAN_ACEPTADO','REGISTRADO','NO_SOLICITADO','legacy-remote') ON CONFLICT DO NOTHING",LEGACY_SALE);
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        // La base es desechable; una nueva ejecucion usa otro @TempDir de claves.
        jdbc.update("UPDATE dian_configuraciones SET datos_json=NULL,secretos_cifrados=NULL,version=version+1");
        context=new AnnotationConfigApplicationContext(Config.class);
        remote=context.getBean(FacturacionElectronicaService.class);
    }
    @AfterAll static void close() {if(context!=null)context.close();}
    @BeforeEach void resetProvider() {
        jdbc.update("UPDATE fiscal_flujo_configuracion SET datos_json=NULL,version=version+1 WHERE id=1");
        reset(context.getBean(FiscalCertificateTrustService.class));
        reset(remote); jdbc.update("UPDATE facturacion_configuracion SET proveedor='DATAICO',version=version+1 WHERE id=1");
        jdbc.update("UPDATE dian_transporte_configuracion SET modo='SIMULACION',version=version+1 WHERE id=1");
        jdbc.update("UPDATE fiscal_entrega_configuracion SET datos_json=NULL,secreto_cifrado=NULL,version=version+1 WHERE id=1");reset(context.getBean(FiscalMailGateway.class));
        reset(context.getBean(AdjustmentGateway.class));
        jdbc.update("INSERT INTO dataico_consecutivos(prefijo,siguiente_numero) VALUES ('FISCALTEST',1) ON CONFLICT DO NOTHING");
        jdbc.update("UPDATE dataico_configuracion SET habilitado=NULL,account_id=NULL,version=version+1 WHERE id=1");
    }
    private static DataSource source() {
        String url=System.getProperty("pos.fiscal.test.url");
        if(!Set.of("jdbc:postgresql://127.0.0.1:55439/posdesktop_fiscal_test","jdbc:postgresql://127.0.0.1:55445/posdesktop_fiscal_test").contains(url))throw new IllegalStateException("Solo base desechable.");
        var source=new DriverManagerDataSource(url,"fiscal_test","fiscal_test_only");var properties=new Properties();properties.setProperty("sslmode","disable");properties.setProperty("connectTimeout","5");properties.setProperty("socketTimeout","15");source.setConnectionProperties(properties);return source;
    }
    @Configuration @EnableTransactionManagement @org.springframework.data.jpa.repository.config.EnableJpaAuditing
    @EnableJpaRepositories(basePackageClasses=FiscalDocumentRepository.class)
    @Import({FiscalJson.class,FiscalSettingsService.class,FiscalEmissionTransactions.class,DataicoFiscalSender.class,
            FacturacionVentaService.class,FiscalDraftService.class,FiscalSignatureService.class,SaleFiscalSnapshotMapper.class,DataicoConfiguracionService.class,
            AdjustmentTransactions.class,AdjustmentService.class,AdjustmentSourceResolver.class,DianTransportTransactions.class,DianTransportService.class,DianTransportSettingsService.class,DianTransportGateways.class,DianSimulationGateway.class,
            FiscalPdfRenderer.class,FiscalDocumentFiles.class,FiscalContainerService.class,FiscalMailTransactions.class,FiscalMailService.class,DianNumberingService.class,DianAcceptanceService.class,
            FiscalIncidentService.class,ContingencyDocumentService.class,PaperSaleImporter.class,com.posdesktop.pos.cierres.service.CierreDiarioAutoSyncService.class,
            FiscalWorkflowSettingsService.class,FiscalWorkflowTransactions.class,WorkflowDocumentService.class,FiscalWorkflowService.class,FiscalTrustSettingsService.class,FiscalSignedEvidenceStore.class})
    static class Config {
        @Bean RevocationGateway revocationGateway(){return mock(RevocationGateway.class);}
        @Bean FiscalCertificateTrustService certificateTrust(FiscalTrustSettingsService settings,RevocationGateway gateway,FiscalTrustCheckRepository checks,FiscalTrustSettingsRepository policies,FiscalJson json){return spy(new FiscalCertificateTrustService(settings,gateway,checks,policies,json));}
        @Bean DataSource dataSource(){return source();}
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source){
            var emf=new LocalContainerEntityManagerFactoryBean();emf.setDataSource(source);emf.setPackagesToScan("com.posdesktop.pos.modelo.relacional");
            emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            emf.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));return emf;
        }
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory emf){return new JpaTransactionManager(emf);}
        @Bean FacturacionElectronicaService remote(){return mock(FacturacionElectronicaService.class);}
        @Bean AdjustmentGateway adjustmentGateway(){return mock(AdjustmentGateway.class);}
        @Bean DianTransportGateway habilitationGateway(){var gateway=mock(DianTransportGateway.class);when(gateway.mode()).thenReturn("HABILITACION");return gateway;}
        @Bean FiscalDeliverySettingsService deliverySettings(FiscalDeliverySettingsRepository repository,FiscalJson json){return new FiscalDeliverySettingsService(repository,json,keys.resolve("delivery.key").toString());}
        @Bean FiscalMailGateway fiscalMailGateway(){return mock(FiscalMailGateway.class);}
        @Bean DataicoProperties properties(){return new DataicoProperties(true,DataicoProperties.DEFAULT_BASE_URL,"11111111-1111-4111-8111-111111111111",null,"token-ficticio-test","FISCALTEST","18760000001","1",false,"PRUEBAS",Duration.ofSeconds(1),Duration.ofSeconds(1));}
        @Bean DataicoTokenCipher dataicoTokenCipher(){return new DataicoTokenCipher(keys.resolve("dataico.key").toString());}
        @Bean FiscalSecretVault vault(FiscalJson json){return new FiscalSecretVault(keys.resolve("fiscal.key").toString(),json);}
        @Bean DianInvoiceDraftGenerator generator(){return new DianInvoiceDraftGenerator();}
    }
    private record Sale(UUID saleId,UUID customerId){ }
    private Sale seed(){
        UUID customer=UUID.randomUUID(),sale=UUID.randomUUID();
        jdbc.update("INSERT INTO clientes_electronicos(id,tipo_identificacion,tipo_persona,identificacion,razon_social,primer_nombre,primer_apellido,direccion,ciudad_codigo_dane,departamento_codigo_dane,pais_codigo) VALUES (?,'CC','NATURAL',?,'CLIENTE PRUEBA','Cliente','Prueba','Calle ficticia','001','05','CO')",customer,Integer.toUnsignedString(customer.hashCode()));
        jdbc.update("INSERT INTO ventas(id,numero_venta,fecha_venta,estado,origen,subtotal,total) VALUES (?,?,'2026-10-30 10:30:00','REGISTRADA','MANUAL',100,100)",sale,"VTA-"+sale.toString().substring(0,10));
        jdbc.update("INSERT INTO detalle_venta(venta_id,tipo_detalle,orden,descripcion,cantidad,precio_unitario,subtotal,total) VALUES (?,'MANUAL',1,'ARTICULO ORIGINAL',1,100,100,100)",sale);
        return new Sale(sale,customer);
    }
    private FacturacionVentaService workflow(){return context.getBean(FacturacionVentaService.class);}
    private FiscalSettingsService settings(){return context.getBean(FiscalSettingsService.class);}
    private static ResultadoEmisionDocumento result(DocumentoElectronico doc){return new ResultadoEmisionDocumento("dataico","REMOTE-"+doc.numero(),doc.numero(),"DIAN_ACEPTADO","CUFE-PRUEBA",null,null,"Recibida",null);}
    private DianNumberingService numbers(){return context.getBean(DianNumberingService.class);}
    private Sale taxableSale(){
        var s=seed();String taxes="[{\"treatment\":\"TAXED\",\"schemeId\":\"01\",\"schemeName\":\"IVA\",\"percent\":19}]";
        jdbc.update("UPDATE detalle_venta SET tributos_json=?,impuesto=19,total=119 WHERE venta_id=?",taxes,s.saleId);
        jdbc.update("UPDATE ventas SET impuesto_total=19,total=119,medio_pago='TRANSFERENCIA_QR' WHERE id=?",s.saleId);
        jdbc.update("UPDATE clientes_electronicos SET responsabilidades_fiscales='R-99-PN',regimen_tributario='ZZ' WHERE id=?",s.customerId);return s;
    }
    private FiscalSettingsService.DianResponse reservationConfig(String env){
        var c=configuration();String prefix="N"+UUID.randomUUID().toString().replace("-","").substring(0,9).toUpperCase(Locale.ROOT);
        var config=new DianConfiguration(c.softwareName(),c.softwareId(),"PRODUCCION".equals(env)?null:c.testSetId(),c.providerNit(),c.providerDv(),c.issuer(),c.issuerOrganization(),new FiscalInvoice.Numbering(prefix,"18760000001",LocalDate.of(2026,1,1),LocalDate.of(2026,12,31),1,100),1);
        var old=settings().dian(env);return settings().saveDian(env,new FiscalSettingsService.SaveDian(old.version(),config,"test-tech","test-pin",null,null));
    }
    @Test void reservationIsConcurrentIdempotentAndUsesPersistedTaxesCustomerAndPayment()throws Exception{
        var config=reservationConfig("PRUEBAS");var sale=taxableSale();numbers().save("PRUEBAS",new DianNumberingService.Save(20,-1,numbers().get("PRUEBAS").context()));
        var request=new DianNumberingService.Reserve(sale.customerId,"PRUEBAS",config.version());
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()){
            var a=executor.submit(()->numbers().reserve(sale.saleId,request));var b=executor.submit(()->numbers().reserve(sale.saleId,request));
            var first=a.get(20,TimeUnit.SECONDS);assertEquals(first.id(),b.get(20,TimeUnit.SECONDS).id());assertTrue(first.number().endsWith("20"));
            var snapshot=context.getBean(FiscalJson.class).read(context.getBean(FiscalDocumentRepository.class).findById(first.id()).orElseThrow().getSnapshotJson(),FiscalDraftService.Snapshot.class);
            assertEquals(new BigDecimal("19"),snapshot.invoice().lines().getFirst().taxes().getFirst().percent());
            assertEquals(new BigDecimal("119.00"),snapshot.invoice().declaredPayable());assertEquals("1",snapshot.profile().paymentForm());assertEquals("47",snapshot.invoice().payment().meansCode());
        }
        assertEquals(21,numbers().get("PRUEBAS").next());assertThrows(FiscalConflictException.class,()->numbers().reserve(sale.saleId,new DianNumberingService.Reserve(UUID.randomUUID(),"PRUEBAS",config.version())));
        assertThrows(RuntimeException.class,()->jdbc.update("UPDATE dian_reservas SET numero=99 WHERE id=?","PRUEBAS|"+sale.saleId));
    }
    @Test void numberingAppliesDefaultsOnlyWhenLegacySaleHasNoTaxCharged(){
        var config=reservationConfig("PRUEBAS");var saved=numbers().save("PRUEBAS",new DianNumberingService.Save(100,-1,numbers().get("PRUEBAS").context()));var legacy=seed();
        var unclassifiedTaxable=taxableSale();
        jdbc.update("UPDATE detalle_venta SET tributos_json=NULL WHERE venta_id=?",unclassifiedTaxable.saleId);
        assertThrows(IllegalArgumentException.class,()->numbers().reserve(unclassifiedTaxable.saleId,new DianNumberingService.Reserve(unclassifiedTaxable.customerId,"PRUEBAS",config.version())));
        assertEquals(100,numbers().get("PRUEBAS").next());

        var document=numbers().reserve(legacy.saleId,new DianNumberingService.Reserve(legacy.customerId,"PRUEBAS",config.version()));
        var snapshot=context.getBean(FiscalJson.class).read(context.getBean(FiscalDocumentRepository.class).findById(document.id()).orElseThrow().getSnapshotJson(),FiscalDraftService.Snapshot.class);
        assertEquals("R-99-PN",snapshot.invoice().customer().taxResponsibilities());
        assertEquals("ZZ",snapshot.invoice().customer().taxSchemeId());
        assertEquals(FiscalInvoice.Treatment.EXCLUDED,snapshot.invoice().lines().getFirst().taxes().getFirst().treatment());
        assertEquals(101,numbers().get("PRUEBAS").next());
        var other=taxableSale();assertThrows(IllegalArgumentException.class,()->numbers().reserve(other.saleId,new DianNumberingService.Reserve(other.customerId,"PRUEBAS",config.version())));
        assertThrows(FiscalConflictException.class,()->numbers().save("PRUEBAS",new DianNumberingService.Save(100,saved.version(),numbers().get("PRUEBAS").context())));
        assertThrows(FiscalConflictException.class,()->numbers().save("PRUEBAS",new DianNumberingService.Save(100,numbers().get("PRUEBAS").version(),"otra-resolucion")));
        assertThrows(RuntimeException.class,()->jdbc.update("UPDATE dian_numeracion SET siguiente=1 WHERE id LIKE ?","PRUEBAS|%|"+config.configuration().numbering().prefix()+"|%"));
    }
    @Test void productionReservationBlocksCrossProviderEmissionAndUnacceptedDelivery()throws Exception{
        try{
            var config=reservationConfig("PRODUCCION");numbers().save("PRODUCCION",new DianNumberingService.Save(1,-1,numbers().get("PRODUCCION").context()));var sale=taxableSale();
            var doc=numbers().reserve(sale.saleId,new DianNumberingService.Reserve(sale.customerId,"PRODUCCION",config.version()));
            assertThrows(FiscalConflictException.class,()->numbers().correct(sale.saleId,new DianNumberingService.Reserve(sale.customerId,"PRODUCCION",config.version())));
            assertEquals("DIAN_DIRECT",jdbc.queryForObject("SELECT proveedor FROM facturacion_operaciones WHERE venta_id=?",String.class,sale.saleId));
            assertThrows(FiscalConflictException.class,()->workflow().emitir(sale.saleId,sale.customerId));verifyNoInteractions(remote);
            var files=context.getBean(FiscalDocumentFiles.class);assertFalse(files.official(doc.id()));assertThrows(IllegalArgumentException.class,()->files.bundle(doc.id(),FiscalPdfRenderer.Paper.A4));
            assertThrows(IllegalArgumentException.class,()->context.getBean(FiscalMailService.class).send(doc.id(),new FiscalMailService.Request(UUID.randomUUID(),"customer@example.test",FiscalPdfRenderer.Paper.A4)));
            verifyNoInteractions(context.getBean(FiscalMailGateway.class));
        }finally{jdbc.update("UPDATE dian_configuraciones SET datos_json=NULL,secretos_cifrados=NULL,version=version+1 WHERE ambiente='PRODUCCION'");}
    }
    @Test void definitiveRejectionCanBeCorrectedWithoutReusingOrAllocatingAnotherNumber(){
        try{
            var config=reservationConfig("PRODUCCION");numbers().save("PRODUCCION",new DianNumberingService.Save(30,-1,numbers().get("PRODUCCION").context()));var sale=taxableSale();var request=new DianNumberingService.Reserve(sale.customerId,"PRODUCCION",config.version());
            var original=numbers().reserve(sale.saleId,request);var identity=com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity.read(original.xml());
            var fixture=new com.posdesktop.pos.modelo.relacional.DianSubmission(original.id(),original.id(),"PRODUCCION|PRODUCCION|RECHAZO-TEST|"+identity.number(),"PRODUCCION",config.configuration().issuer().identification(),original.number(),"Invoice",identity.key(),null,"test-reject-"+UUID.randomUUID()+".zip","test.xml",new byte[]{1},"a".repeat(64),"b".repeat(64),"LOCAL_CRYPTOGRAPHIC_ONLY");
            fixture.finish("RECHAZADO",null,"RECHAZO FICTICIO PARA PRUEBAS",null);context.getBean(DianSubmissionRepository.class).saveAndFlush(fixture);
            jdbc.update("UPDATE clientes_electronicos SET primer_nombre='Nombre corregido' WHERE id=?",sale.customerId);
            var corrected=numbers().correct(sale.saleId,request);assertEquals(original.number(),corrected.number());assertNotEquals(original.id(),corrected.id());assertEquals(31,numbers().get("PRODUCCION").next());
            assertEquals(original.xml(),context.getBean(FiscalDocumentRepository.class).findById(original.id()).orElseThrow().getXml());
            assertEquals(corrected.id(),numbers().reserve(sale.saleId,request).id());
            assertFalse(context.getBean(DianNumberReservationRepository.class).isCurrentProductionDocument(original.id()));assertTrue(context.getBean(DianNumberReservationRepository.class).isCurrentProductionDocument(corrected.id()));
            assertThrows(FiscalConflictException.class,()->numbers().correct(sale.saleId,request));verifyNoInteractions(remote);
        }finally{jdbc.update("UPDATE dian_configuraciones SET datos_json=NULL,secretos_cifrados=NULL,version=version+1 WHERE ambiente='PRODUCCION'");}
    }
    @Test void productionSoapAndDefinitiveBundleAreTestableLocallyWithoutEnablingRealTransmission()throws Exception{
        try{
            reservationConfig("PRUEBAS");transportCertificate();var testRow=context.getBean(DianSettingsRepository.class).findById("PRUEBAS").orElseThrow();
            var secret=context.getBean(FiscalSecretVault.class).decrypt(testRow.getSecretosCifrados(),"PRUEBAS");
            var config=reservationConfig("PRODUCCION");config=settings().saveDian("PRODUCCION",new FiscalSettingsService.SaveDian(config.version(),config.configuration(),null,null,secret.certificateBase64(),secret.certificatePassword()));
            numbers().save("PRODUCCION",new DianNumberingService.Save(1,-1,numbers().get("PRODUCCION").context()));var sale=taxableSale();
            var doc=numbers().reserve(sale.saleId,new DianNumberingService.Reserve(sale.customerId,"PRODUCCION",config.version()));
            var signed=context.getBean(FiscalSignatureService.class).sign(doc.id());assertFalse(signed.trustVerified());
            var simulated=transport().prepare(signed.id());assertEquals("PRODUCCION",simulated.getEnvironment());assertNull(simulated.getTestSetId());
            assertEquals("RECIBIDO",transportService().execute(simulated.getId(),false).getState());transportService().execute(simulated.getId(),true);assertEquals("ACEPTADO",transportService().execute(simulated.getId(),true).getState());
            var files=context.getBean(FiscalDocumentFiles.class);assertFalse(files.official(signed.id()));
            var transportSettings=context.getBean(DianTransportSettingsService.class);transportSettings.save(new DianTransportSettingsService.Save("PRODUCCION",transportSettings.get().version()));
            var real=transport().prepare(signed.id());assertThrows(IllegalArgumentException.class,()->transportService().execute(real.getId(),false));assertTrue(transport().history(real.getId()).isEmpty());
            // Test fixture only: model a future, fully validated certificate and DIAN response; no HTTP call.
            // This positive delivery fixture models external trust; real validator cases use an isolated CA in FiscalCertificateIntegrationTest.
            doAnswer(invocation->{java.util.List<java.security.cert.X509Certificate> chain=invocation.getArgument(0);return new FiscalCertificateTrustService.Report(UUID.randomUUID(),true,com.posdesktop.pos.invoicing.infrastructure.signature.CertificateTrust.hash(chain.getFirst()),invocation.getArgument(2),0,Instant.now(),Instant.now().plusSeconds(60),"FICTICIO SOLO TEST",List.of(),List.of(),List.of());}).when(context.getBean(FiscalCertificateTrustService.class)).require(anyList(),eq("PRODUCCION"),anyString());
            var acceptedCopy=context.getBean(FiscalSignatureService.class).sign(doc.id());
            String ar=signedResponseFixture(files.document(acceptedCopy.id()).getXml());var identity=com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity.read(files.document(acceptedCopy.id()).getXml());
            var verification=new com.posdesktop.pos.invoicing.infrastructure.signature.ApplicationResponseVerifier().verify(ar,identity.number(),identity.key(),Set.of(),Instant.now());
            var delivery=context.getBean(FiscalDeliverySettingsService.class);var initial=delivery.get();var smtp=new FiscalDeliverySettingsService.Configuration("SIMULACION","",587,"STARTTLS","","","Test",Set.of(verification.certificateSha256()));delivery.save(new FiscalDeliverySettingsService.Save(smtp,initial.version(),null));
            var reply=new com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.Reply(com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.State.ACCEPTED,null,"00","FICTICIO - SOLO TEST",List.of(),ar);
            var fixture=new com.posdesktop.pos.modelo.relacional.DianSubmission(acceptedCopy.id(),doc.id(),"PRODUCCION|PRODUCCION|FICTICIO|"+identity.number(),"PRODUCCION",real.getIssuerNit(),real.getNumber(),"Invoice",identity.key(),null,"fixture-"+real.getZipName(),real.getXmlName(),real.getZipBytes(),real.getZipHash(),real.getCertificateHash(),"ONAC_CHAIN_AND_REVOCATION_VALIDATED");
            fixture.finish("ACEPTADO",null,"FICTICIO - SIN ENVIO",context.getBean(FiscalJson.class).write(reply));context.getBean(DianSubmissionRepository.class).saveAndFlush(fixture);
            assertTrue(files.official(acceptedCopy.id()));boolean container=false;
            try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(files.bundle(acceptedCopy.id(),FiscalPdfRenderer.Paper.MM80)))){
                for(java.util.zip.ZipEntry entry;(entry=zip.getNextEntry())!=null;){assertFalse(entry.getName().startsWith("PRUEBAS-"));byte[] bytes=zip.readAllBytes();
                    if(entry.getName().endsWith("-AttachedDocument.xml")){container=true;String xml=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);assertTrue(com.posdesktop.pos.invoicing.infrastructure.xml.OfflineUblValidator.dian19Container().validate(xml).structurallyValid());assertFalse(xml.contains("SIN VALIDEZ FISCAL"));assertEquals("1",DianInvoiceDraftGenerator.parse(xml).getElementsByTagNameNS(DianInvoiceDraftGenerator.CBC,"ProfileExecutionID").item(0).getTextContent());}
                }
            }assertTrue(container);
            var noteSource=context.getBean(AdjustmentSourceResolver.class).resolve("DIAN_DIRECT",doc.id());
            String suffix=UUID.randomUUID().toString().replace("-","").substring(0,7).toUpperCase(Locale.ROOT);notes().configure(noteSource,new AdjustmentTransactions.Configure(notes().numbering(noteSource).version(),"C"+suffix,1,"D"+suffix,1));
            for(var kind:List.of(AdjustmentKind.RETURN,AdjustmentKind.INCREASE)){
                var note=notes().create(noteSource,noteRequest(noteSource,kind,"1"));assertEquals("PRODUCCION",note.getEnvironment());
                assertTrue(context.getBean(DianNumberReservationRepository.class).isCurrentProductionDocument(note.getDocumentId()));
                var signedNote=context.getBean(FiscalSignatureService.class).sign(note.getDocumentId());var packet=transport().prepare(signedNote.id());
                assertEquals(kind.credit()?"91":"92",packet.getTypeCode());assertThrows(IllegalArgumentException.class,()->transportService().execute(packet.getId(),false));assertTrue(transport().history(packet.getId()).isEmpty());
            }
            verifyNoInteractions(remote);
        }finally{jdbc.update("UPDATE dian_configuraciones SET datos_json=NULL,secretos_cifrados=NULL,version=version+1 WHERE ambiente='PRODUCCION'");}
    }

    private void setupWorkflow(){reservationConfig("PRUEBAS");numbers().save("PRUEBAS",new DianNumberingService.Save(1,-1,numbers().get("PRUEBAS").context()));}
    private FiscalIncidentService incidents(){return context.getBean(FiscalIncidentService.class);}
    private ContingencyDocumentService contingencies(){return context.getBean(ContingencyDocumentService.class);}
    private FiscalWorkflowService flows(){return context.getBean(FiscalWorkflowService.class);}
    private String declarationPdf()throws Exception{try(var d=new org.apache.pdfbox.pdmodel.PDDocument();var bytes=new java.io.ByteArrayOutputStream()){d.addPage(new org.apache.pdfbox.pdmodel.PDPage());d.save(bytes);return Base64.getEncoder().encodeToString(bytes.toByteArray());}}
    private FiscalIncidentService.Summary incident(String kind)throws Exception{return incidents().declare(new FiscalIncidentService.Declare(UUID.randomUUID(),"PRUEBAS",kind,LocalDateTime.of(2026,10,30,8,0),"DIAN".equals(kind)?"https://www.dian.gov.co/aviso-prueba":"DECLARACION FICTICIA Y COMUNICACION SOLO TEST", "FACTURADOR".equals(kind)?declarationPdf():null));}
    private void closeIncident(FiscalIncidentService.Summary i){if(incidents().history().stream().filter(v->v.id().equals(i.id())).findFirst().orElseThrow().restoredAt()==null)incidents().restore(i.id(),new FiscalIncidentService.Restore(i.version(),FiscalIncidentService.now().withNano(0)));}
    @Test void completeWorkflowUsesOneReservationAndOnePostAndOneMailRequest()throws Exception{
        setupWorkflow();transportCertificate();var sale=taxableSale();var options=context.getBean(FiscalWorkflowSettingsService.class);var old=options.get();options.save(new FiscalWorkflowSettingsService.Save(new FiscalWorkflowSettingsService.Configuration(true,"PRUEBAS","MM80",true),old.version()));jdbc.update("UPDATE clientes_electronicos SET email='local-test@example.invalid' WHERE id=?",sale.customerId);
        var result=flows().invoice(sale.saleId,sale.customerId);assertEquals("SIMULACION_COMPLETA",result.state(),result.message());assertTrue(result.canPrint());assertTrue(result.message().contains("Sin aceptaci"));
        var replay=flows().invoice(sale.saleId,sale.customerId);assertEquals(result.id(),replay.id());assertEquals(result.documentId(),replay.documentId());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM dian_reservas WHERE id=?",Integer.class,"PRUEBAS|"+sale.saleId));assertEquals(1,transport().history(result.submissionId()).stream().filter(e->e.getAction().startsWith("Send")).count());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM fiscal_correos WHERE documento_id=?",Integer.class,result.documentId()));verifyNoInteractions(remote,context.getBean(AdjustmentGateway.class));
    }
    @Test void acceptedHabilitationWorkflowCompletesWithoutDeliveringToCustomer() throws Exception {
        setupWorkflow();
        transportCertificate();
        var sale = taxableSale();
        var source = numbers().reserve(sale.saleId, new DianNumberingService.Reserve(
                sale.customerId, "PRUEBAS", settings().dian("PRUEBAS").version()));
        var signed = context.getBean(FiscalSignatureService.class).sign(source.id());
        var mode = context.getBean(DianTransportSettingsService.class);
        mode.save(new DianTransportSettingsService.Save("HABILITACION", mode.get().version()));
        var packet = transport().prepare(signed.id());
        // Model the persisted result after the transport has verified DIAN's signed response.
        packet.finish("ACEPTADO", null, "Respuesta de la prueba", null);
        context.getBean(DianSubmissionRepository.class).saveAndFlush(packet);
        var preferences = context.getBean(FiscalWorkflowSettingsService.class);
        preferences.save(new FiscalWorkflowSettingsService.Save(
                new FiscalWorkflowSettingsService.Configuration(true, "PRUEBAS", "MM80", true), preferences.get().version()));
        jdbc.update("UPDATE clientes_electronicos SET email='local-test@example.invalid' WHERE id=?", sale.customerId);

        var result = flows().invoice(sale.saleId, sale.customerId);

        assertEquals("COMPLETO", result.state(), result.message());
        assertEquals(packet.getId(), result.submissionId());
        assertFalse(result.continueAutomatically());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM fiscal_correos WHERE documento_id=?",Integer.class,result.documentId()));
    }
    @Test void interruptedSignatureResumesSameSourceAndKeepsLeaseExclusive()throws Exception{
        setupWorkflow();var sale=taxableSale();var row=context.getBean(DianSettingsRepository.class).findById("PRUEBAS").orElseThrow();
        // Remove only this disposable fixture certificate, preserving PIN and technical key.
        var vault=context.getBean(FiscalSecretVault.class);var secret=vault.decrypt(row.getSecretosCifrados(),"PRUEBAS");jdbc.update("UPDATE dian_configuraciones SET secretos_cifrados=?,version=version+1 WHERE ambiente='PRUEBAS'",vault.encrypt(new FiscalSecretVault.Secrets("PRUEBAS",secret.technicalKey(),secret.softwarePin(),null,null)));
        var first=flows().invoice(sale.saleId,sale.customerId);assertEquals("BLOQUEADO",first.state());assertEquals("FIRMAR",first.phase());var source=first.documentId();
        var tx=context.getBean(FiscalWorkflowTransactions.class);var claim=tx.claim(first.id());assertNotNull(claim.owner());assertNull(tx.claim(first.id()).owner());tx.stop(claim,"BLOQUEADO","fixture");
        transportCertificate();var resumed=flows().advance(first.id());assertEquals("SIMULACION_COMPLETA",resumed.state(),resumed.message());assertEquals(source,transport().get(resumed.submissionId()).getSourceDocumentId());assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM dian_reservas WHERE id=?",Integer.class,"PRUEBAS|"+sale.saleId));
    }
    @Test void paperTranscriptionIsIdempotentKeepsOriginalDateAndUsesSyncAfterRecovery()throws Exception{
        setupWorkflow();transportCertificate();var sale=taxableSale();var i=incident("FACTURADOR");try{
            var auth=new FiscalInvoice.Numbering("P"+UUID.randomUUID().toString().substring(0,7),"18760000002",LocalDate.of(2026,1,1),LocalDate.of(2026,12,31),1,100);
            var request=new ContingencyDocumentService.Paper(UUID.randomUUID(),i.id(),sale.saleId,sale.customerId,LocalDateTime.of(2026,10,30,10,30),auth,12,List.of(),com.posdesktop.pos.modelo.enumeraciones.MedioPagoVenta.EFECTIVO,null,null);
            var d=contingencies().paper(request);assertEquals(d.id(),contingencies().paper(request).id());assertEquals("03",d.code());assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM ventas WHERE id=?",Integer.class,sale.saleId));
            var pending=flows().contingency(d.id());assertEquals("ESPERA_RESTABLECIMIENTO",pending.state(),pending.message());assertEquals("PREPARADO",transport().get(pending.submissionId()).getState());assertThrows(FiscalConflictException.class,()->transportService().execute(pending.submissionId(),false));assertTrue(transport().history(pending.submissionId()).isEmpty());
            var ended=incidents().restore(i.id(),new FiscalIncidentService.Restore(i.version(),FiscalIncidentService.now().withNano(0)));assertEquals(ended.restoredAt().plusHours(48),ended.deadline());
            var done=flows().advance(pending.id());assertEquals("SIMULACION_COMPLETA",done.state(),done.message());assertEquals("SendBillSync",transport().history(done.submissionId()).getFirst().getAction());assertEquals(1,transport().history(done.submissionId()).size());assertTrue(contingencies().documents(i.id()).getFirst().state().contains("ACEPTADO"));
            assertThrows(RuntimeException.class,()->jdbc.update("UPDATE fiscal_contingencia_documentos SET number='OTRO' WHERE documento_id=?",d.id()));assertThrows(RuntimeException.class,()->jdbc.update("DELETE FROM fiscal_contingencias WHERE id=?",i.id()));
        }finally{closeIncident(i);}
    }
    @Test void importPaperCreatesExactlyOneHistoricalSaleAndNeverACurrentDaySale()throws Exception{
        setupWorkflow();var customer=taxableSale().customerId;var i=incident("FACTURADOR");try{
            var auth=new FiscalInvoice.Numbering("I"+UUID.randomUUID().toString().substring(0,7),"18760000003",LocalDate.of(2026,1,1),LocalDate.of(2026,12,31),1,100);var at=LocalDateTime.of(2026,10,30,11,0);
            var items=List.of(new com.posdesktop.pos.ventas.api.dto.RegistrarDetalleVentaRequest("PAPEL ORIGINAL",new BigDecimal("2"),new BigDecimal("100"),List.of(new FiscalInvoice.Tax(FiscalInvoice.Treatment.TAXED,"01","IVA",new BigDecimal("19")))));
            var r=new ContingencyDocumentService.Paper(UUID.randomUUID(),i.id(),null,customer,at,auth,3,items,com.posdesktop.pos.modelo.enumeraciones.MedioPagoVenta.EFECTIVO,new BigDecimal("238"),null);
            var first=contingencies().paper(r);assertEquals(first.id(),contingencies().paper(r).id());assertEquals(at,jdbc.queryForObject("SELECT fecha_venta FROM ventas WHERE id=?",LocalDateTime.class,first.saleId()));assertEquals(new BigDecimal("238.00"),jdbc.queryForObject("SELECT total FROM ventas WHERE id=?",BigDecimal.class,first.saleId()));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM ventas WHERE numero_venta=?",Integer.class,"CTG-"+r.requestId().toString().replace("-","")));
        }finally{closeIncident(i);}
    }
    @Test void dianContingencyKeepsCufeBlocksOldPreparedPacketAndDeliversTestContainerWithoutAr()throws Exception{
        setupWorkflow();transportCertificate();var sale=taxableSale();var original=numbers().reserve(sale.saleId,new DianNumberingService.Reserve(sale.customerId,"PRUEBAS",settings().dian("PRUEBAS").version()));var signed=context.getBean(FiscalSignatureService.class).sign(original.id());var old=transport().prepare(signed.id());var i=incident("DIAN");try{
            var d=contingencies().dian(original.id(),i.id());assertEquals(d.id(),contingencies().dian(original.id(),i.id()).id());var files=context.getBean(FiscalDocumentFiles.class);assertEquals(com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity.read(files.document(original.id()).getXml()).key(),com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity.read(files.document(d.id()).getXml()).key());
            var pending=flows().contingency(d.id());assertEquals("ESPERA_RESTABLECIMIENTO",pending.state(),pending.message());assertFalse(files.contingencyDeliverable(pending.documentId()));
            boolean container=false;try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(files.bundle(pending.documentId(),FiscalPdfRenderer.Paper.MM80)))){for(java.util.zip.ZipEntry entry;(entry=zip.getNextEntry())!=null;){byte[] bytes=zip.readAllBytes();if(entry.getName().endsWith("-AttachedDocument.xml")){container=true;String xml=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);assertFalse(xml.contains("<ApplicationResponse"));assertTrue(xml.contains("SIN VALIDEZ FISCAL"));assertTrue(com.posdesktop.pos.invoicing.infrastructure.xml.OfflineUblValidator.dian19Container().validate(xml).structurallyValid());}}}assertTrue(container);
            closeIncident(i);assertThrows(FiscalConflictException.class,()->transportService().execute(old.getId(),false));assertEquals("SIMULACION_COMPLETA",flows().advance(pending.id()).state());
        }finally{closeIncident(i);}
    }

    @Test void linkedUnclassifiedSaleRequiresExplicitTreatmentAndNeverChangesCommercialAmounts()throws Exception{
        setupWorkflow();var sale=seed();jdbc.update("UPDATE clientes_electronicos SET responsabilidades_fiscales='R-99-PN',regimen_tributario='ZZ' WHERE id=?",sale.customerId);var i=incident("FACTURADOR");try{
            var auth=new FiscalInvoice.Numbering("L"+UUID.randomUUID().toString().substring(0,7),"18760000004",LocalDate.of(2026,1,1),LocalDate.of(2026,12,31),1,100);var at=LocalDateTime.of(2026,10,30,10,30);
            var line=new com.posdesktop.pos.ventas.api.dto.RegistrarDetalleVentaRequest("ARTICULO ORIGINAL",BigDecimal.ONE,new BigDecimal("100"),List.of(new FiscalInvoice.Tax(FiscalInvoice.Treatment.EXCLUDED,"01","IVA",BigDecimal.ZERO)));
            var r=new ContingencyDocumentService.Paper(UUID.randomUUID(),i.id(),sale.saleId,sale.customerId,at,auth,7,List.of(line),com.posdesktop.pos.modelo.enumeraciones.MedioPagoVenta.EFECTIVO,null,null);var d=contingencies().paper(r);
            assertEquals(sale.saleId,d.saleId());assertNull(jdbc.queryForObject("SELECT tributos_json FROM detalle_venta WHERE venta_id=?",String.class,sale.saleId));assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT total FROM ventas WHERE id=?",BigDecimal.class,sale.saleId));
        }finally{closeIncident(i);}
    }
    @Test void uncertainWorkflowQueriesExistingPacketAndNeverRepeatsPost()throws Exception{
        setupWorkflow();transportCertificate();var sale=taxableSale();var flow=context.getBean(WorkflowDocumentService.class).startInvoice(sale.saleId,sale.customerId);var tx=context.getBean(FiscalWorkflowTransactions.class);var claim=tx.claim(flow.getId());var raw=context.getBean(WorkflowDocumentService.class).prepare(flow);var signed=context.getBean(FiscalSignatureService.class).sign(raw);var packet=transport().prepare(signed.id());packet.finish("INCIERTO",null,"fixture: respuesta perdida",null);context.getBean(DianSubmissionRepository.class).saveAndFlush(packet);tx.checkpoint(claim,"CONSULTAR",raw,signed.id(),packet.getId());tx.stop(claim,"PENDIENTE","fixture");
        var done=flows().advance(flow.getId());assertEquals("SIMULACION_COMPLETA",done.state(),done.message());assertEquals(packet.getId(),done.submissionId());assertEquals(0,transport().history(packet.getId()).stream().filter(e->e.getAction().startsWith("Send")).count());assertEquals(2,transport().history(packet.getId()).size());
    }
    @Test void activeIncidentPreventsNoteCreationAndProductionRequiresGenuineAcceptance()throws Exception{
        var source=noteSource();var i=incident("DIAN");try{assertThrows(FiscalConflictException.class,()->notes().create(source,noteRequest(source,AdjustmentKind.RETURN,"1")));}finally{closeIncident(i);}
        try{var c=reservationConfig("PRODUCCION");numbers().save("PRODUCCION",new DianNumberingService.Save(1,-1,numbers().get("PRODUCCION").context()));var sale=taxableSale();var raw=numbers().reserve(sale.saleId,new DianNumberingService.Reserve(sale.customerId,"PRODUCCION",c.version()));assertThrows(IllegalArgumentException.class,()->context.getBean(AdjustmentSourceResolver.class).resolve("DIAN_DIRECT",raw.id()));}finally{jdbc.update("UPDATE dian_configuraciones SET datos_json=NULL,secretos_cifrados=NULL,version=version+1 WHERE ambiente='PRODUCCION'");}
    }
    private void accept(){when(remote.emitir(eq("dataico"),any())).thenAnswer(i->result(i.getArgument(1)));}
    @Test void certificateAuditIsPersistentAndImmutableWithoutInstallingAnyAuthority(){
        var report=context.getBean(FiscalCertificateTrustService.class).validate(List.of(),"PRUEBAS","860324218");assertFalse(report.passed());assertEquals(report.id(),context.getBean(FiscalCertificateTrustService.class).report(report.id()).id());
        assertThrows(RuntimeException.class,()->jdbc.update("UPDATE fiscal_certificado_validaciones SET aprobado=TRUE WHERE id=?",report.id()));assertThrows(RuntimeException.class,()->jdbc.update("DELETE FROM fiscal_certificado_validaciones WHERE id=?",report.id()));
        assertNull(jdbc.queryForObject("SELECT datos_json FROM fiscal_confianza_configuracion WHERE ambiente='PRUEBAS'",String.class));
    }

    @Test void migracionConservaHistorialYProveedorAunqueCambieSeleccion(){
        assertEquals("V24__sugerencias_articulos.sql",jdbc.queryForObject("SELECT script FROM flyway_schema_history WHERE version='24'",String.class));
        assertEquals(4,jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version LIKE '20261119.%' AND success",Integer.class));
        assertEquals("DATAICO",jdbc.queryForObject("SELECT proveedor FROM facturas_electronicas WHERE venta_id=?",String.class,LEGACY_SALE));
        settings().saveProvider(new FiscalSettingsService.SaveProvider("DIAN_DIRECT",settings().provider().version()));
        var cached=workflow().emitir(LEGACY_SALE,UUID.randomUUID());assertEquals("legacy-remote",cached.identificadorExterno());verifyNoInteractions(remote);
        var s=seed();assertThrows(UnsupportedOperationException.class,()->workflow().emitir(s.saleId,s.customerId));verifyNoInteractions(remote);
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM facturacion_operaciones WHERE venta_id=?",Integer.class,s.saleId));
    }
    @Test void dobleSolicitudConcurrenteEnviaUnaSolaVezYRepiteResultadoConfirmado() throws Exception {
        var s=seed();CountDownLatch sending=new CountDownLatch(1),finish=new CountDownLatch(1);
        when(remote.emitir(eq("dataico"),any())).thenAnswer(i->{sending.countDown();if(!finish.await(10,TimeUnit.SECONDS))throw new IllegalStateException();return result(i.getArgument(1));});
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var first=executor.submit(()->workflow().emitir(s.saleId,s.customerId));assertTrue(sending.await(10,TimeUnit.SECONDS));
            assertThrows(FiscalConflictException.class,()->workflow().emitir(s.saleId,s.customerId));finish.countDown();
            var response=first.get(10,TimeUnit.SECONDS);assertEquals(response,workflow().emitir(s.saleId,s.customerId));
        } finally {finish.countDown();}
        verify(remote,times(1)).emitir(eq("dataico"),any());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM documentos_fiscales WHERE venta_id=?",Integer.class,s.saleId));
    }
    @Test void timeoutConservaReservaYConsultaSinHacerOtroPost(){
        var s=seed();when(remote.emitir(eq("dataico"),any())).thenThrow(new DataicoApiException("Timeout",new ResourceAccessException("Timeout")));
        assertThrows(DataicoApiException.class,()->workflow().emitir(s.saleId,s.customerId));
        var operation=context.getBean(FiscalOperationRepository.class).findById(s.saleId).orElseThrow();assertEquals("INCIERTO",operation.getEstado());
        var doc=context.getBean(FiscalDocumentRepository.class).findById(operation.getDocumentoId()).orElseThrow();
        long reserved=Long.parseLong(doc.getNumero().substring("FISCALTEST".length()));
        assertTrue(jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class)>reserved);
        assertThrows(FiscalConflictException.class,()->workflow().emitir(s.saleId,s.customerId));
        when(remote.consultarFactura("dataico",doc.getNumero())).thenReturn(new ResultadoEmisionDocumento("dataico","remote-after-timeout",Long.toString(reserved),"DIAN_ACEPTADO",null,null,null,"Recibida",null));
        assertEquals("remote-after-timeout",workflow().consultarIntento(s.saleId).identificadorExterno());verify(remote,times(1)).emitir(eq("dataico"),any());
    }
    @Test void rechazoSeguroPermiteReintentoExplicitoConElSnapshotOriginal(){
        var s=seed();var unauthorized=HttpClientErrorException.create(HttpStatus.UNAUTHORIZED,"Unauthorized",HttpHeaders.EMPTY,new byte[0],java.nio.charset.StandardCharsets.UTF_8);
        when(remote.emitir(eq("dataico"),any())).thenThrow(new DataicoApiException("401",unauthorized));assertThrows(DataicoApiException.class,()->workflow().emitir(s.saleId,s.customerId));
        assertEquals("ERROR_SEGURO",context.getBean(FiscalOperationRepository.class).findById(s.saleId).orElseThrow().getEstado());
        jdbc.update("UPDATE detalle_venta SET descripcion='CAMBIO POSTERIOR' WHERE venta_id=?",s.saleId);
        accept();workflow().reintentar(s.saleId,s.customerId);
        var captured=org.mockito.ArgumentCaptor.forClass(DocumentoElectronico.class);verify(remote,times(2)).emitir(eq("dataico"),captured.capture());
        assertEquals(captured.getAllValues().get(0),captured.getAllValues().get(1));assertEquals("ARTICULO ORIGINAL",captured.getValue().lineas().getFirst().descripcion());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM documentos_fiscales WHERE venta_id=?",Integer.class,s.saleId));
    }
    @Test void evidenciaEsInmutableYProveedorNoSePuedeReasignarEnSql(){
        var s=seed();accept();workflow().emitir(s.saleId,s.customerId);
        assertThrows(RuntimeException.class,()->jdbc.update("UPDATE documentos_fiscales SET snapshot_json='{}' WHERE venta_id=?",s.saleId));
        assertThrows(RuntimeException.class,()->jdbc.update("DELETE FROM documentos_fiscales WHERE venta_id=?",s.saleId));
        assertThrows(RuntimeException.class,()->jdbc.update("UPDATE facturacion_operaciones SET proveedor='DIAN_DIRECT' WHERE venta_id=?",s.saleId));
        assertThrows(RuntimeException.class,()->jdbc.update("UPDATE facturas_electronicas SET proveedor='DIAN_DIRECT' WHERE venta_id=?",s.saleId));
    }
    @Test void configuracionInvalidaNoReservaNiContactaProveedor(){
        var s=seed();jdbc.update("UPDATE dataico_configuracion SET habilitado=false WHERE id=1");
        Long before=jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class);
        assertThrows(FiscalPreflightException.class,()->workflow().emitir(s.saleId,s.customerId));verifyNoInteractions(remote);
        assertEquals(before,jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM documentos_fiscales WHERE venta_id=?",Integer.class,s.saleId));
    }
    @Test void correccionExplicitaDelProveedorConservaAmbosIntentos(){
        var s=seed();Long before=jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class);long suggested=before+5;
        var error=HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR,"Error",HttpHeaders.EMPTY,new byte[0],java.nio.charset.StandardCharsets.UTF_8);
        when(remote.emitir(eq("dataico"),any())).thenThrow(new DataicoApiException("El siguiente número 'FISCALTEST"+suggested+"'",error)).thenAnswer(i->result(i.getArgument(1)));
        workflow().emitir(s.saleId,s.customerId);
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM documentos_fiscales WHERE venta_id=?",Integer.class,s.saleId));
        assertEquals(suggested+1,jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class));
        var operation=context.getBean(FiscalOperationRepository.class).findById(s.saleId).orElseThrow();var record=context.getBean(FiscalDocumentRepository.class).findById(operation.getDocumentoId()).orElseThrow();
        var payload=context.getBean(FiscalJson.class).read(record.getSnapshotJson(),DataicoSalePayload.class);
        assertEquals(Long.toString(suggested),payload.document().numero());assertTrue(payload.providerRequestJson().contains(Long.toString(suggested)));verify(remote,times(2)).emitir(eq("dataico"),any());
    }
    @Test void cambiarCuentaNoRedirigeReintentoYProveedorDelDocumentoPermaneceDataico(){
        var s=seed();var error=HttpClientErrorException.create(HttpStatus.UNAUTHORIZED,"Unauthorized",HttpHeaders.EMPTY,new byte[0],java.nio.charset.StandardCharsets.UTF_8);
        when(remote.emitir(eq("dataico"),any())).thenThrow(new DataicoApiException("401",error));assertThrows(DataicoApiException.class,()->workflow().emitir(s.saleId,s.customerId));
        jdbc.update("UPDATE dataico_configuracion SET account_id='22222222-2222-4222-8222-222222222222' WHERE id=1");
        assertThrows(FiscalPreflightException.class,()->workflow().reintentar(s.saleId,s.customerId));verify(remote,times(1)).emitir(eq("dataico"),any());
        jdbc.update("UPDATE dataico_configuracion SET account_id=NULL WHERE id=1");settings().saveProvider(new FiscalSettingsService.SaveProvider("DIAN_DIRECT",settings().provider().version()));
        accept();workflow().reintentar(s.saleId,s.customerId);assertEquals("DATAICO",context.getBean(FiscalOperationRepository.class).findById(s.saleId).orElseThrow().getProveedor());
    }
    @Test void certificadoInvalidoNoSobrescribeConfiguracionNiSecretos(){
        var before=settings().dian("PRUEBAS");
        assertThrows(IllegalArgumentException.class,()->settings().saveDian("PRUEBAS",new FiscalSettingsService.SaveDian(before.version(),configuration(),"clave-nueva","pin-nuevo",Base64.getEncoder().encodeToString(new byte[]{1,2,3}),"incorrecta")));
        assertEquals(before,settings().dian("PRUEBAS"));
    }
    @Test void ambientesYSecretosSeparadosYGuardadoConVersionOptimista(){
        var config=configuration();var settings=settings();var initial=settings.dian("PRUEBAS");
        var saved=settings.saveDian("PRUEBAS",new FiscalSettingsService.SaveDian(initial.version(),config,"technical-key-test","pin-test",null,null));
        assertTrue(saved.technicalKeyConfigured());assertTrue(saved.softwarePinConfigured());
        String encrypted=jdbc.queryForObject("SELECT secretos_cifrados FROM dian_configuraciones WHERE ambiente='PRUEBAS'",String.class);
        assertFalse(encrypted.contains("technical-key-test"));assertFalse(encrypted.contains("pin-test"));
        var publicJson=context.getBean(FiscalJson.class).write(saved);assertFalse(publicJson.contains("pin-test"));assertFalse(publicJson.contains("technical-key-test"));
        assertThrows(FiscalConflictException.class,()->settings.saveDian("PRUEBAS",new FiscalSettingsService.SaveDian(initial.version(),config,null,null,null,null)));
        var production=settings.dian("PRODUCCION");assertNull(production.configuration());assertFalse(production.softwarePinConfigured());
        assertThrows(IllegalStateException.class,()->context.getBean(FiscalSecretVault.class).decrypt(encrypted,"PRODUCCION"));
        var preserved=settings.saveDian("PRUEBAS",new FiscalSettingsService.SaveDian(saved.version(),config,"","",null,null));assertTrue(preserved.softwarePinConfigured());
    }
    @Test void borradorPersisteSnapshotYXmlSinConsumirNumeroNiMarcarEnvio(){
        var settings=settings();var loaded=settings.dian("PRUEBAS");var saved=settings.saveDian("PRUEBAS",new FiscalSettingsService.SaveDian(loaded.version(),configuration(),"technical-key-test","pin-test",null,null));
        var s=seed();var drafts=context.getBean(FiscalDraftService.class);
        var request=new FiscalDraftService.Request(s.customerId,"PRUEBAS",saved.version(),1,"R-99-PN","ZZ","1","10",LocalDate.of(2026,10,30),
                List.of(new FiscalDraftService.LineClassification(1,"94",List.of(new FiscalInvoice.Tax(FiscalInvoice.Treatment.EXCLUDED,"01","IVA",BigDecimal.ZERO)))),List.of(),List.of());
        Long before=jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class);
        var draft=drafts.generate(s.saleId,request);var replay=drafts.generate(s.saleId,request);
        assertEquals(draft.id(),replay.id());assertFalse(draft.readyToTransmit());assertTrue(draft.xml().contains("ARTICULO ORIGINAL"));
        jdbc.update("UPDATE detalle_venta SET descripcion='DESPUES' WHERE venta_id=?",s.saleId);
        var record=context.getBean(FiscalDocumentRepository.class).findById(draft.id()).orElseThrow();assertTrue(record.getSnapshotJson().contains("ARTICULO ORIGINAL"));assertEquals(draft.xml(),record.getXml());
        assertFalse(record.getSnapshotJson().contains("technical-key-test"));assertFalse(record.getSnapshotJson().contains("pin-test"));
        assertEquals(before,jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM facturas_electronicas WHERE venta_id=?",Integer.class,s.saleId));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM facturacion_operaciones WHERE venta_id=?",Integer.class,s.saleId));verifyNoInteractions(remote);
    }
    @Test void firmaCopiaLocalConservaOriginalYNoEmiteNiConsumeConsecutivos()throws Exception {
        var loaded=settings().dian("PRUEBAS");
        Path file=keys.resolve("local-signature.p12");
        String executable=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"keytool.exe":"keytool").toString();
        var builder=new ProcessBuilder(executable,"-genkeypair","-alias","test","-keyalg","RSA","-keysize","2048","-dname","CN=SOLO TEST POSDesktop, C=CO","-startdate","-1d","-validity","90","-storetype","PKCS12","-keystore",file.toString(),"-storepass:env","POS_FISCAL_TEST_PASS","-noprompt").redirectErrorStream(true);
        builder.environment().put("POS_FISCAL_TEST_PASS","test-only-password");var process=builder.start();String output=new String(process.getInputStream().readAllBytes());assertEquals(0,process.waitFor(),output);
        String certificate=Base64.getEncoder().encodeToString(java.nio.file.Files.readAllBytes(file));
        var saved=settings().saveDian("PRUEBAS",new FiscalSettingsService.SaveDian(loaded.version(),configuration(),"tech-test","pin-test",certificate,"test-only-password"));
        var s=seed();
        var request=new FiscalDraftService.Request(s.customerId,"PRUEBAS",saved.version(),1,"R-99-PN","ZZ","1","10",LocalDate.of(2026,10,30),
                List.of(new FiscalDraftService.LineClassification(1,"94",List.of(new FiscalInvoice.Tax(FiscalInvoice.Treatment.EXCLUDED,"01","IVA",BigDecimal.ZERO)))),List.of(),List.of());
        var draft=context.getBean(FiscalDraftService.class).generate(s.saleId,request);
        var signatures=context.getBean(FiscalSignatureService.class);var repo=context.getBean(FiscalDocumentRepository.class);
        Long before=jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class);
        // La firma debe usar el snapshot, aunque luego cambie la venta de origen.
        jdbc.update("UPDATE detalle_venta SET descripcion='CAMBIO POSTERIOR' WHERE venta_id=?",s.saleId);
        var signed=signatures.sign(draft.id());assertTrue(signed.signatureValid());assertFalse(signed.trustVerified());assertFalse(signed.readyToTransmit());
        var evidence=repo.findById(signed.id()).orElseThrow();assertTrue(evidence.getXml().contains("ARTICULO ORIGINAL"));assertFalse(evidence.getXml().contains("CAMBIO POSTERIOR"));
        assertEquals(draft.xml(),repo.findById(draft.id()).orElseThrow().getXml());assertTrue(signatures.verify(signed.id()).valid());
        assertFalse(evidence.getSnapshotJson().contains("test-only-password"));assertFalse(evidence.getSnapshotJson().contains(certificate));
        assertThrows(IllegalArgumentException.class,()->signatures.sign(signed.id()));
        assertEquals(before,jdbc.queryForObject("SELECT siguiente_numero FROM dataico_consecutivos WHERE prefijo='FISCALTEST'",Long.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM facturacion_operaciones WHERE venta_id=?",Integer.class,s.saleId));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM facturas_electronicas WHERE venta_id=?",Integer.class,s.saleId));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM documentos_fiscales WHERE venta_id=?",Integer.class,s.saleId));verifyNoInteractions(remote);
    }
    private AdjustmentSource noteSource(){
        var c=configuration();String prefix="P"+UUID.randomUUID().toString().replace("-","").substring(0,9).toUpperCase(Locale.ROOT);
        var config=new DianConfiguration(c.softwareName(),c.softwareId(),c.testSetId(),c.providerNit(),c.providerDv(),c.issuer(),c.issuerOrganization(),new FiscalInvoice.Numbering(prefix,"18760000001",LocalDate.of(2026,1,1),LocalDate.of(2026,12,31),1,100),1);
        var old=settings().dian("PRUEBAS");var saved=settings().saveDian("PRUEBAS",new FiscalSettingsService.SaveDian(old.version(),config,"test-tech","test-pin",null,null));
        var sale=seed();jdbc.update("UPDATE detalle_venta SET cantidad=3,subtotal=300,total=300 WHERE venta_id=?",sale.saleId);jdbc.update("UPDATE ventas SET subtotal=300,total=300 WHERE id=?",sale.saleId);
        var r=new FiscalDraftService.Request(sale.customerId,"PRUEBAS",saved.version(),1,"R-99-PN","ZZ","1","10",LocalDate.of(2026,10,30),List.of(new FiscalDraftService.LineClassification(1,"94",List.of(new FiscalInvoice.Tax(FiscalInvoice.Treatment.EXCLUDED,"01","IVA",BigDecimal.ZERO)))),List.of(),List.of());
        var d=context.getBean(FiscalDraftService.class).generate(sale.saleId,r);var source=context.getBean(AdjustmentSourceResolver.class).resolve("DIAN_DIRECT",d.id());configureNotes(source);return source;
    }
    private AdjustmentTransactions notes(){return context.getBean(AdjustmentTransactions.class);}
    private void configureNotes(AdjustmentSource source){var n=notes().numbering(source);notes().configure(source,new AdjustmentTransactions.Configure(n.version(),n.creditPrefix(),n.creditNext(),n.debitPrefix(),n.debitNext()));}
    private AdjustmentTransactions.Request noteRequest(AdjustmentSource s,AdjustmentKind kind,String qty){return new AdjustmentTransactions.Request(UUID.randomUUID(),s.provider(),s.id(),s.hash(),kind,"Motivo de prueba",List.of(new AdjustmentCalculator.Selection(1,new BigDecimal(qty),kind==AdjustmentKind.INCREASE?BigDecimal.TEN:BigDecimal.ZERO)));}
    @Test void devolucionReservaCantidadesConIdempotenciaYNoCambiaVenta(){
        var s=noteSource();var r=noteRequest(s,AdjustmentKind.RETURN,"1");var row=notes().create(s,r);assertEquals(row.getId(),notes().create(s,r).getId());
        assertThrows(FiscalConflictException.class,()->notes().create(s,new AdjustmentTransactions.Request(r.requestId(),r.provider(),r.sourceId(),r.sourceHash(),r.kind(),"otro",r.lines())));
        assertEquals(new BigDecimal("1"),notes().reservations(s).getFirst().line().quantity());
        assertThrows(IllegalArgumentException.class,()->notes().create(s,noteRequest(s,AdjustmentKind.RETURN,"3")));
        assertThrows(IllegalArgumentException.class,()->notes().create(s,noteRequest(s,AdjustmentKind.CANCELLATION,"0")));
        assertEquals(new BigDecimal("300.00"),jdbc.queryForObject("SELECT total FROM ventas WHERE id=?",BigDecimal.class,s.saleId()));
        long sequence=notes().numbering(s).creditNext();notes().discard(row.getId());assertTrue(notes().reservations(s).isEmpty());assertEquals(sequence,notes().numbering(s).creditNext());
        assertThrows(RuntimeException.class,()->jdbc.update("UPDATE ajustes_fiscales SET snapshot_json='{}' WHERE id=?",row.getId()));
        assertThrows(RuntimeException.class,()->jdbc.update("DELETE FROM ajustes_fiscales WHERE id=?",row.getId()));verifyNoInteractions(remote,context.getBean(AdjustmentGateway.class));
    }
    @Test void dosDevolucionesConcurrentesNoExcedenCantidadOriginal()throws Exception{
        var s=noteSource();var tasks=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{var a=tasks.submit(()->{start.await();try{notes().create(s,noteRequest(s,AdjustmentKind.RETURN,"2"));return true;}catch(IllegalArgumentException e){return false;}});
            var b=tasks.submit(()->{start.await();try{notes().create(s,noteRequest(s,AdjustmentKind.RETURN,"2"));return true;}catch(IllegalArgumentException e){return false;}});start.countDown();assertNotEquals(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
            assertEquals(1,notes().reservations(s).size());assertEquals(new BigDecimal("2"),notes().reservations(s).getFirst().line().quantity());
        }finally{tasks.shutdownNow();}
    }
    @Test void anulacionEIncrementoGeneranXmlDistintosSinTransporte(){
        var s=noteSource();var cancel=notes().create(s,noteRequest(s,AdjustmentKind.CANCELLATION,"0"));var doc=context.getBean(FiscalDocumentRepository.class).findById(cancel.getDocumentId()).orElseThrow();
        assertEquals(new BigDecimal("300.00"),cancel.getTotal());assertTrue(doc.getXml().contains("CreditNote"));assertTrue(doc.getXml().contains(s.cufe()));assertThrows(IllegalArgumentException.class,()->notes().create(s,noteRequest(s,AdjustmentKind.RETURN,"1")));
        var other=noteSource();var increase=notes().create(other,noteRequest(other,AdjustmentKind.INCREASE,"1"));var debit=context.getBean(FiscalDocumentRepository.class).findById(increase.getDocumentId()).orElseThrow();assertTrue(debit.getXml().contains("DebitNote"));assertTrue(debit.getXml().contains("RequestedMonetaryTotal"));assertEquals(new BigDecimal("10.00"),increase.getTotal());
        assertThrows(IllegalArgumentException.class,()->notes().claim(increase.getId(),false));verifyNoInteractions(remote,context.getBean(AdjustmentGateway.class));
    }
    private AdjustmentSource dataicoNoteSource(){
        var seed=seed();var line=new FiscalInvoice.Line("SKU","ORIGINAL",new BigDecimal("3"),"94",new BigDecimal("100"),BigDecimal.ZERO,BigDecimal.ZERO,List.of(new FiscalInvoice.Tax(FiscalInvoice.Treatment.EXCLUDED,"01","Sin tributos",BigDecimal.ZERO)));
        var s=new AdjustmentSource(UUID.randomUUID(),seed.saleId,seed.customerId,"DATAICO","PRUEBAS","test-note-account",DataicoProperties.DEFAULT_BASE_URL,"FEE"+UUID.randomUUID(),"remote-original",null,LocalDate.of(2026,10,30),"Cliente",new BigDecimal("300"),List.of(line),null,Map.of("items",List.of(Map.of("sku","SKU","description","ORIGINAL","quantity",3,"price",100))),"a".repeat(64));configureNotes(s);return s;
    }
    @Test void timeoutDataicoBloqueaSegundoPostYConsultaSinReenviar(){
        var s=dataicoNoteSource();var note=notes().create(s,noteRequest(s,AdjustmentKind.RETURN,"1"));var gateway=context.getBean(AdjustmentGateway.class);var service=context.getBean(AdjustmentService.class);
        when(gateway.send(any())).thenThrow(new ResourceAccessException("timeout"));assertEquals("INCIERTO",service.send(note.getId(),false).state());assertThrows(FiscalConflictException.class,()->service.send(note.getId(),false));
        when(gateway.consult(any())).thenReturn(new AdjustmentGateway.Result("remote-note",note.getNumber(),"DIAN_ACEPTADO",null,null,"OK"));assertEquals("RECIBIDO",service.send(note.getId(),true).state());
        when(gateway.consult(any())).thenThrow(new ResourceAccessException("consulta timeout"));assertEquals("RECIBIDO",service.send(note.getId(),true).state());verify(gateway,times(1)).send(any());
        assertThrows(IllegalArgumentException.class,()->notes().discard(note.getId()));
    }
    @Test void rechazoSeguroReutilizaNumeroYSnapshotAunqueCambieVenta(){
        var s=dataicoNoteSource();var note=notes().create(s,noteRequest(s,AdjustmentKind.INCREASE,"1"));var gateway=context.getBean(AdjustmentGateway.class);var service=context.getBean(AdjustmentService.class);
        when(gateway.send(any())).thenThrow(HttpClientErrorException.create(HttpStatus.UNAUTHORIZED,"unauthorized",HttpHeaders.EMPTY,new byte[0],null));assertEquals("ERROR_SEGURO",service.send(note.getId(),false).state());
        jdbc.update("UPDATE detalle_venta SET descripcion='CAMBIADO' WHERE venta_id=?",s.saleId());
        doAnswer(i->{AdjustmentSnapshot snapshot=i.getArgument(0);assertEquals(note.getNumber(),snapshot.number());assertEquals("ORIGINAL",snapshot.plan().allocations().getFirst().line().description());return new AdjustmentGateway.Result("remote-note",snapshot.number(),"DIAN_PENDIENTE",null,null,"OK");}).when(gateway).send(any());
        assertEquals("RECIBIDO",service.send(note.getId(),false).state());verify(gateway,times(2)).send(any());
    }
    private void transportCertificate()throws Exception{
        Path file=keys.resolve("transport-"+UUID.randomUUID()+".p12");
        String executable=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"keytool.exe":"keytool").toString();
        var builder=new ProcessBuilder(executable,"-genkeypair","-alias","test","-keyalg","RSA","-keysize","2048","-dname","CN=SOLO TEST TRANSPORTE, C=CO","-startdate","-1d","-validity","90","-storetype","PKCS12","-keystore",file.toString(),"-storepass:env","POS_FISCAL_TEST_PASS","-noprompt").redirectErrorStream(true);builder.environment().put("POS_FISCAL_TEST_PASS","test-only-password");var p=builder.start();String output=new String(p.getInputStream().readAllBytes());assertEquals(0,p.waitFor(),output);
        var c=settings().dian("PRUEBAS");settings().saveDian("PRUEBAS",new FiscalSettingsService.SaveDian(c.version(),c.configuration(),null,null,Base64.getEncoder().encodeToString(java.nio.file.Files.readAllBytes(file)),"test-only-password"));
    }
    private DianTransportTransactions transport(){return context.getBean(DianTransportTransactions.class);}
    private DianTransportService transportService(){return context.getBean(DianTransportService.class);}
    @Test void transporteSimulaFacturaDevolucionYAjusteSinCambiarVentasNiDataico()throws Exception{
        var source=noteSource();transportCertificate();var signatures=context.getBean(FiscalSignatureService.class);
        var credit=notes().create(source,noteRequest(source,AdjustmentKind.RETURN,"1"));var debit=notes().create(source,noteRequest(source,AdjustmentKind.INCREASE,"1"));
        for(UUID document:List.of(source.id(),credit.getDocumentId(),debit.getDocumentId())){
            var signed=signatures.sign(document);var packet=transport().prepare(signed.id());assertEquals(packet.getId(),transport().prepare(signed.id()).getId());
            assertEquals("PREPARADO",packet.getState());assertEquals("SIMULACION",packet.getMode());
            assertEquals("RECIBIDO",transportService().execute(packet.getId(),false).getState());
            assertThrows(FiscalConflictException.class,()->transportService().execute(packet.getId(),false));
            assertEquals("PENDIENTE",transportService().execute(packet.getId(),true).getState());assertEquals("ACEPTADO",transportService().execute(packet.getId(),true).getState());
            assertEquals(3,transport().history(packet.getId()).size());assertTrue(transport().get(packet.getId()).getTrackId().startsWith("SIM-"));
            assertThrows(RuntimeException.class,()->jdbc.update("UPDATE dian_envios SET contenido_zip=? WHERE id=?",new byte[]{1},packet.getId()));
            assertThrows(RuntimeException.class,()->jdbc.update("DELETE FROM dian_intercambios WHERE envio_id=?",packet.getId()));
        }
        assertThrows(FiscalConflictException.class,()->notes().discard(credit.getId()));
        assertEquals(new BigDecimal("300.00"),jdbc.queryForObject("SELECT total FROM ventas WHERE id=?",BigDecimal.class,source.saleId()));verifyNoInteractions(remote,context.getBean(AdjustmentGateway.class));
    }
    @Test void prepararEsConcurrenteYUnTimeoutSoloPermiteConsultaSinReenvio()throws Exception{
        var source=noteSource();transportCertificate();UUID signed=context.getBean(FiscalSignatureService.class).sign(source.id()).id();
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()){
            var a=executor.submit(()->transport().prepare(signed));var b=executor.submit(()->transport().prepare(signed));assertEquals(a.get(15,TimeUnit.SECONDS).getId(),b.get(15,TimeUnit.SECONDS).getId());
        }
        var packet=transport().list(signed).getFirst();var claim=transport().claim(packet.getId(),false);
        assertThrows(FiscalConflictException.class,()->transport().claim(packet.getId(),false));assertThrows(FiscalConflictException.class,()->transport().claim(packet.getId(),true));
        transport().complete(claim,"SendTestSetAsync","<request/>",null,null,new com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.Reply(com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.State.UNKNOWN,null,null,"Timeout",List.of(),null));
        assertEquals("INCIERTO",transport().get(packet.getId()).getState());assertThrows(FiscalConflictException.class,()->transport().claim(packet.getId(),false));
        var settings=context.getBean(DianTransportSettingsService.class);settings.save(new DianTransportSettingsService.Save("HABILITACION",settings.get().version()));
        assertEquals("PENDIENTE",transportService().execute(packet.getId(),true).getState());assertEquals("SIMULACION",transport().get(packet.getId()).getMode());
        assertEquals("ACEPTADO",transportService().execute(packet.getId(),true).getState());
        assertTrue(transport().history(packet.getId()).get(1).getResponseXml().contains("GetStatusResponse"));
        assertThrows(IllegalArgumentException.class,()->context.getBean(FiscalSignatureService.class).sign(source.id()));
        settings.save(new DianTransportSettingsService.Save("SIMULACION",settings.get().version()));var another=context.getBean(FiscalSignatureService.class).sign(source.id());assertThrows(FiscalConflictException.class,()->transport().prepare(another.id()));
    }
    @Test void certificadoLocalNoPermiteRedRealYVersionDeModoImpideSobrescribir()throws Exception{
        var source=noteSource();transportCertificate();UUID signed=context.getBean(FiscalSignatureService.class).sign(source.id()).id();
        var settings=context.getBean(DianTransportSettingsService.class);var old=settings.get();settings.save(new DianTransportSettingsService.Save("HABILITACION",old.version()));assertThrows(FiscalConflictException.class,()->settings.save(new DianTransportSettingsService.Save("SIMULACION",old.version())));
        var packet=transport().prepare(signed);assertThrows(IllegalArgumentException.class,()->transportService().execute(packet.getId(),false));assertEquals("PREPARADO",transport().get(packet.getId()).getState());assertTrue(transport().history(packet.getId()).isEmpty());
        var real=context.getBean("habilitationGateway",DianTransportGateway.class);verify(real,never()).exchange(any(),any());
        transport().cancel(packet.getId());assertEquals("CANCELADO",transport().get(packet.getId()).getState());assertThrows(FiscalConflictException.class,()->transport().prepare(signed));
        assertThrows(IllegalArgumentException.class,()->context.getBean(FiscalSignatureService.class).sign(source.id()));
        settings.save(new DianTransportSettingsService.Save("SIMULACION",settings.get().version()));var corrected=context.getBean(FiscalSignatureService.class).sign(source.id());settings.save(new DianTransportSettingsService.Save("HABILITACION",settings.get().version()));assertEquals("PREPARADO",transport().prepare(corrected.id()).getState());assertThrows(IllegalArgumentException.class,()->transportService().execute(transport().list(corrected.id()).getFirst().getId(),false));
    }
    @Test void reusesSameHabilitationPackageOnlyOnceAfterSecurityFaultAndDocumentNotFound() throws Exception {
        var source = noteSource();
        transportCertificate();
        var mode = context.getBean(DianTransportSettingsService.class);
        mode.save(new DianTransportSettingsService.Save("HABILITACION", mode.get().version()));
        var trust = context.getBean(FiscalCertificateTrustService.class);
        var proof = UUID.randomUUID();
        doReturn(new FiscalCertificateTrustService.Report(proof,true,null,null,0,Instant.now(),
                Instant.now().plusSeconds(60),"SOLO PRUEBA",List.of(),List.of(),List.of()))
                .when(trust).require(anyList(),eq("PRUEBAS"),anyString());
        doReturn(true).when(trust).current(eq(proof),eq("PRUEBAS"),anyString(),anyString());
        var signed = context.getBean(FiscalSignatureService.class).sign(source.id());
        var packet = transport().prepare(signed.id());
        String fault = """
                <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"><s:Body>
                  <s:Fault><s:Code><s:Value>s:Sender</s:Value><s:Subcode>
                    <s:Value xmlns:a="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">a:InvalidSecurity</s:Value>
                  </s:Subcode></s:Code></s:Fault>
                </s:Body></s:Envelope>
                """;
        var refused = new com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.Reply(
                com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.State.UNKNOWN,
                null,null,"HTTP 500",List.of(),null);
        var notFound = new com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.Reply(
                com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.State.PENDING,
                null,"66","Documento no encontrado.",List.of(),null);

        var first = transport().claim(packet.getId(),false,proof);
        assertEquals("INCIERTO",transport().complete(first,"SendTestSetAsync","<request/>",fault,500,refused).getState());
        assertThrows(FiscalConflictException.class,()->transport().claim(packet.getId(),false,proof));
        var query = transport().claim(packet.getId(),true,proof);
        var prepared = transport().complete(query,"GetStatus","<request/>","<response/>",200,notFound);
        assertEquals(packet.getId(),prepared.getId());
        assertEquals(packet.getNumber(),prepared.getNumber());
        assertEquals("PREPARADO",prepared.getState());

        var retry = transport().claim(packet.getId(),false,proof);
        transport().complete(retry,"SendTestSetAsync","<request/>",fault,500,refused);
        var secondQuery = transport().claim(packet.getId(),true,proof);
        assertEquals("PENDIENTE",transport().complete(secondQuery,"GetStatus","<request/>","<response/>",200,notFound).getState());
        assertThrows(FiscalConflictException.class,()->transport().claim(packet.getId(),false,proof));
    }
    @Test void ajusteDescartadoBloqueaPaqueteYaPreparado()throws Exception{
        var source=noteSource();transportCertificate();var note=notes().create(source,noteRequest(source,AdjustmentKind.RETURN,"1"));var signed=context.getBean(FiscalSignatureService.class).sign(note.getDocumentId());var packet=transport().prepare(signed.id());notes().discard(note.getId());assertThrows(IllegalArgumentException.class,()->transport().claim(packet.getId(),false));
    }
    @Test void pdfYPaqueteConservanDatosXmlYCorreoSimuladoEsIdempotente()throws Exception{
        var source=noteSource();var files=context.getBean(FiscalDocumentFiles.class);var mail=context.getBean(FiscalMailService.class);var gateway=context.getBean(FiscalMailGateway.class);
        jdbc.update("UPDATE detalle_venta SET descripcion='CAMBIO QUE NO DEBE IMPRIMIRSE' WHERE venta_id=?",source.saleId());
        try(var pdf=org.apache.pdfbox.Loader.loadPDF(files.pdf(source.id(),FiscalPdfRenderer.Paper.MM80))){String text=new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);assertTrue(text.contains("ARTICULO ORIGINAL"));assertFalse(text.contains("CAMBIO QUE NO DEBE IMPRIMIRSE"));assertTrue(text.contains("SIN VALIDEZ FISCAL"));}
        UUID requestId=UUID.randomUUID();var request=new FiscalMailService.Request(requestId,"recipient@example.test",FiscalPdfRenderer.Paper.MM80);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()){var a=executor.submit(()->mail.send(source.id(),request));var b=executor.submit(()->mail.send(source.id(),request));assertEquals(a.get(20,TimeUnit.SECONDS).getId(),b.get(20,TimeUnit.SECONDS).getId());}
        var attempt=context.getBean(FiscalMailTransactions.class).get(requestId);assertEquals("SIMULADO",attempt.getState());assertEquals(attempt.getId(),mail.send(source.id(),request).getId());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM fiscal_correos WHERE documento_id=?",Integer.class,source.id()));
        try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(attempt.getBundle()))){boolean foundXml=false,foundPdf=false;for(java.util.zip.ZipEntry entry;(entry=zip.getNextEntry())!=null;){byte[] data=zip.readAllBytes();if(entry.getName().endsWith(".xml")){assertEquals(files.document(source.id()).getXml(),new String(data,java.nio.charset.StandardCharsets.UTF_8));foundXml=true;}if(entry.getName().endsWith(".pdf"))foundPdf=true;}assertTrue(foundXml&&foundPdf);}
        assertThrows(RuntimeException.class,()->jdbc.update("UPDATE fiscal_correos SET paquete=? WHERE id=?",new byte[]{1},requestId));
        assertThrows(FiscalConflictException.class,()->mail.send(source.id(),new FiscalMailService.Request(requestId,"other@example.test",FiscalPdfRenderer.Paper.MM80)));verifyNoInteractions(gateway,remote);
    }
    private void smtpSettings(){var service=context.getBean(FiscalDeliverySettingsService.class);var loaded=service.get();service.save(new FiscalDeliverySettingsService.Save(new FiscalDeliverySettingsService.Configuration("SMTP","smtp.example.test",587,"STARTTLS","test-user","sender@example.test","Empresa de prueba",Set.of()),loaded.version(),"smtp-secret-only-test"));}
    @Test void smtpCifraCredencialesYTimeoutNoDisparaOtroEnvio()throws Exception{
        var source=noteSource();smtpSettings();String encrypted=jdbc.queryForObject("SELECT secreto_cifrado FROM fiscal_entrega_configuracion WHERE id=1",String.class);assertFalse(encrypted.contains("smtp-secret-only-test"));assertFalse(context.getBean(FiscalJson.class).write(context.getBean(FiscalDeliverySettingsService.class).get()).contains("smtp-secret-only-test"));
        var gateway=context.getBean(FiscalMailGateway.class);doThrow(new IllegalStateException("Timeout de prueba")).when(gateway).send(any(),any(),anyString(),anyString(),any());
        var request=new FiscalMailService.Request(UUID.randomUUID(),"recipient@example.test",FiscalPdfRenderer.Paper.A4);var mail=context.getBean(FiscalMailService.class);assertEquals("INCIERTO",mail.send(source.id(),request).getState());assertEquals("INCIERTO",mail.send(source.id(),request).getState());
        assertThrows(FiscalConflictException.class,()->mail.send(source.id(),new FiscalMailService.Request(UUID.randomUUID(),request.recipient(),request.paper())));verify(gateway,times(1)).send(any(),any(),anyString(),anyString(),any());
    }
    @Test void smtpAutenticacionRechazadaPermiteCorregirSinReutilizarLaSolicitud(){
        var source=noteSource();smtpSettings();var gateway=context.getBean(FiscalMailGateway.class);doThrow(new FiscalMailAuthenticationException()).doNothing().when(gateway).send(any(),any(),anyString(),anyString(),any());var mail=context.getBean(FiscalMailService.class);var request=new FiscalMailService.Request(UUID.randomUUID(),"recipient@example.test",FiscalPdfRenderer.Paper.A4);assertEquals("RECHAZADO",mail.send(source.id(),request).getState());assertEquals("RECHAZADO",mail.send(source.id(),request).getState());assertEquals("ENVIADO",mail.send(source.id(),new FiscalMailService.Request(UUID.randomUUID(),request.recipient(),request.paper())).getState());verify(gateway,times(2)).send(any(),any(),anyString(),anyString(),any());
    }
    @Test void configuracionEntregaExigeTlsHuellasValidasYVersion(){
        var service=context.getBean(FiscalDeliverySettingsService.class);var initial=service.get();var invalid=new FiscalDeliverySettingsService.Configuration("SMTP","smtp.example.test",25,"LOCAL","","sender@example.test","Prueba",Set.of());assertThrows(IllegalArgumentException.class,()->service.save(new FiscalDeliverySettingsService.Save(invalid,initial.version(),null)));
        service.save(new FiscalDeliverySettingsService.Save(FiscalDeliverySettingsService.defaults(),initial.version(),null));assertThrows(FiscalConflictException.class,()->service.save(new FiscalDeliverySettingsService.Save(FiscalDeliverySettingsService.defaults(),initial.version(),null)));
    }
    private String signedResponseFixture(String sourceXml)throws Exception{
        var identity=com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity.read(sourceXml);
        String cbc=DianInvoiceDraftGenerator.CBC,cac=DianInvoiceDraftGenerator.CAC,ext=DianInvoiceDraftGenerator.EXT;
        String xml="<ApplicationResponse xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:ApplicationResponse-2\" xmlns:cbc=\""+cbc+"\" xmlns:cac=\""+cac+"\" xmlns:ext=\""+ext+"\"><ext:UBLExtensions><ext:UBLExtension><ext:ExtensionContent/></ext:UBLExtension></ext:UBLExtensions><cbc:ID>AR-SOLO-PRUEBAS</cbc:ID><cbc:IssueDate>"+LocalDate.now(java.time.ZoneOffset.ofHours(-5))+"</cbc:IssueDate><cbc:IssueTime>10:00:00-05:00</cbc:IssueTime><cac:DocumentResponse><cac:Response><cbc:ResponseCode>02</cbc:ResponseCode></cac:Response><cac:DocumentReference><cbc:ID>"+identity.number()+"</cbc:ID><cbc:UUID>"+identity.key()+"</cbc:UUID></cac:DocumentReference></cac:DocumentResponse></ApplicationResponse>";
        var row=context.getBean(DianSettingsRepository.class).findById("PRUEBAS").orElseThrow();var secrets=context.getBean(FiscalSecretVault.class).decrypt(row.getSecretosCifrados(),"PRUEBAS");
        var store=java.security.KeyStore.getInstance("PKCS12");char[] password=secrets.certificatePassword().toCharArray();try{store.load(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(secrets.certificateBase64())),password);
            var doc=DianInvoiceDraftGenerator.parse(xml);var factory=javax.xml.crypto.dsig.XMLSignatureFactory.getInstance("DOM");var digest=factory.newDigestMethod(javax.xml.crypto.dsig.DigestMethod.SHA256,null);
            var ref=factory.newReference("",digest,List.of(factory.newTransform(javax.xml.crypto.dsig.Transform.ENVELOPED,(javax.xml.crypto.dsig.spec.TransformParameterSpec)null),factory.newTransform(javax.xml.crypto.dsig.CanonicalizationMethod.EXCLUSIVE,(javax.xml.crypto.dsig.spec.TransformParameterSpec)null)),null,null);
            var info=factory.newSignedInfo(factory.newCanonicalizationMethod(javax.xml.crypto.dsig.CanonicalizationMethod.EXCLUSIVE,(javax.xml.crypto.dsig.spec.C14NMethodParameterSpec)null),factory.newSignatureMethod(javax.xml.crypto.dsig.SignatureMethod.RSA_SHA256,null),List.of(ref));var keyInfo=factory.getKeyInfoFactory().newKeyInfo(List.of(factory.getKeyInfoFactory().newX509Data(List.of(store.getCertificate("test")))));
            var signing=new javax.xml.crypto.dsig.dom.DOMSignContext(store.getKey("test",password),doc.getElementsByTagNameNS(ext,"ExtensionContent").item(0));signing.setDefaultNamespacePrefix("ds");factory.newXMLSignature(info,keyInfo).sign(signing);var out=new java.io.StringWriter();javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(new javax.xml.transform.dom.DOMSource(doc),new javax.xml.transform.stream.StreamResult(out));return out.toString();
        }finally{Arrays.fill(password,'\0');}
    }
    @Test void respuestaFirmadaContenedorYCorreoSmtpRecorrenElFlujoCompletoLocal()throws Exception{
        var source=noteSource();transportCertificate();UUID documentId=context.getBean(FiscalSignatureService.class).sign(source.id()).id();var files=context.getBean(FiscalDocumentFiles.class);String xml=files.document(documentId).getXml();String ar=signedResponseFixture(xml);
        var packet=transport().prepare(documentId);var send=transport().claim(packet.getId(),false);var parser=new com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser();
        transport().complete(send,"SendTestSetAsync","<request-prueba/>","<response-prueba/>",200,new com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.Reply(com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.State.RECEIVED,"SIM-PIPELINE",null,"SIMULACION LOCAL",List.of(),null));
        String soap="<s:Envelope xmlns:s=\""+com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.SOAP+"\"><s:Body><GetStatusZipResponse xmlns=\""+com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.WCF+"\"><GetStatusZipResult xmlns:r=\""+com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.RESPONSE+"\"><r:DianResponse><r:IsValid>true</r:IsValid><r:StatusCode>00</r:StatusCode><r:StatusMessage>SIMULACION LOCAL</r:StatusMessage><r:XmlDocumentKey>"+packet.getDocumentKey()+"</r:XmlDocumentKey><r:XmlFileName>"+packet.getXmlName()+"</r:XmlFileName><r:XmlBase64Bytes>"+Base64.getEncoder().encodeToString(ar.getBytes(java.nio.charset.StandardCharsets.UTF_8))+"</r:XmlBase64Bytes></r:DianResponse></GetStatusZipResult></GetStatusZipResponse></s:Body></s:Envelope>";
        var result=parser.status(soap,"GetStatusZip",packet.getDocumentKey(),packet.getXmlName());assertEquals(com.posdesktop.pos.invoicing.infrastructure.transport.DianSoapResponseParser.State.ACCEPTED,result.state());transport().complete(transport().claim(packet.getId(),true),"GetStatusZip","<query-prueba/>",soap,200,result);
        var verified=files.verifyResponses(documentId).getFirst().signature();assertTrue(verified.signatureValid());assertTrue(verified.correlated());assertFalse(verified.trusted());
        try(var smtp=new LocalSmtpFixture()){
            var settings=context.getBean(FiscalDeliverySettingsService.class);var loaded=settings.get();settings.save(new FiscalDeliverySettingsService.Save(new FiscalDeliverySettingsService.Configuration("SMTP","127.0.0.1",smtp.port(),"LOCAL","","sender@example.test","PRUEBAS LOCALES",Set.of()),loaded.version(),null));
            var gateway=context.getBean(FiscalMailGateway.class);doAnswer(i->{new SmtpFiscalMailGateway().send(i.getArgument(0),i.getArgument(1),i.getArgument(2),i.getArgument(3),i.getArgument(4));return null;}).when(gateway).send(any(),any(),anyString(),anyString(),any());
            var mail=context.getBean(FiscalMailService.class).send(documentId,new FiscalMailService.Request(UUID.randomUUID(),"receiver@example.test",FiscalPdfRenderer.Paper.MM80));assertEquals("ENVIADO",mail.getState());var message=smtp.message();assertTrue(message.getSubject().contains("SIN VALIDEZ FISCAL"));var multipart=(jakarta.mail.Multipart)message.getContent();byte[] attachment=null;for(int i=0;i<multipart.getCount();i++)if(multipart.getBodyPart(i).getFileName()!=null)attachment=multipart.getBodyPart(i).getInputStream().readAllBytes();assertNotNull(attachment);assertArrayEquals(mail.getBundle(),attachment);
            boolean containerFound=false;try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(attachment))){for(java.util.zip.ZipEntry entry;(entry=zip.getNextEntry())!=null;){byte[] bytes=zip.readAllBytes();if(entry.getName().endsWith("-AttachedDocument.xml")){containerFound=true;String container=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);assertTrue(new com.posdesktop.pos.invoicing.infrastructure.signature.DianXadesSignature().verify(container,Instant.now()).valid());assertTrue(com.posdesktop.pos.invoicing.infrastructure.xml.OfflineUblValidator.dian19Container().validate(container).structurallyValid());var content=DianInvoiceDraftGenerator.parse(container);var descriptions=content.getElementsByTagNameNS(DianInvoiceDraftGenerator.CBC,"Description");assertTrue(java.util.stream.IntStream.range(0,descriptions.getLength()).anyMatch(j->xml.equals(descriptions.item(j).getTextContent())));assertTrue(java.util.stream.IntStream.range(0,descriptions.getLength()).anyMatch(j->ar.equals(descriptions.item(j).getTextContent())));}}}assertTrue(containerFound);
        }
    }
    private static DianConfiguration configuration(){
        var party=new FiscalInvoice.Party("31","860324218","1","EMPRESA FICTICIA","R-99-PN","ZZ","No aplica",new FiscalInvoice.Address("Calle ficticia","05001","Medellin","05","Antioquia","CO"));
        return new DianConfiguration("Software ficticio",UUID.fromString("11111111-1111-4111-8111-111111111111"),UUID.fromString("22222222-2222-4222-8222-222222222222"),"860324218","1",party,"1",new FiscalInvoice.Numbering("PRUEBA","18760000001",LocalDate.of(2026,1,1),LocalDate.of(2026,12,31),1,100),1);
    }
}
