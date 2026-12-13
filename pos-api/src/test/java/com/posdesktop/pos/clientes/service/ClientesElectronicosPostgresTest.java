package com.posdesktop.pos.clientes.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.posdesktop.pos.repositorio.relacional.ClienteElectronicoRepositorio;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

/** Creates and drops only a uniquely named test schema. */
@EnabledIfSystemProperty(named = "pos.test.jdbc-url", matches = ".+")
class ClientesElectronicosPostgresTest {
    private static final String SCHEMA = "clientes_test_" + UUID.randomUUID().toString().replace("-", "");
    private static JdbcTemplate admin;
    private static EntityManagerFactory emf;

    @BeforeAll
    static void iniciar() {
        String url = System.getProperty("pos.test.jdbc-url");
        String user = System.getProperty("pos.test.jdbc-user", "postgres");
        String password = System.getProperty("pos.test.jdbc-password", "");
        admin = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        admin.execute("CREATE SCHEMA " + SCHEMA);
        var source = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA, user, password);
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V13__clientes_facturacion_electronica.sql")).execute(source);
        var jdbc = new JdbcTemplate(source);
        jdbc.update("""
                INSERT INTO clientes_electronicos (id, tipo_identificacion, tipo_persona, identificacion, razon_social,
                  primer_nombre, segundo_nombre, primer_apellido)
                VALUES (?, 'CC', 'NATURAL', '222222222222', 'CONSUMIDOR FINAL', 'CONSUMIDOR', NULL, 'FINAL'),
                  (?, 'NIT', 'JURIDICA', '900123456', 'COMERCIALIZADORA EJEMPLO SAS', NULL, NULL, NULL),
                  (?, 'CC', 'NATURAL', '12345678', 'MARIA ELENA RUIZ', 'MARIA', 'ELENA', 'RUIZ')
                """, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(source);
        factory.setPackagesToScan("com.posdesktop.pos.modelo.relacional");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "none",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl"));
        factory.afterPropertiesSet();
        emf = factory.getObject();
    }

    @AfterAll
    static void cerrar() {
        if (emf != null) emf.close();
        if (admin != null) admin.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Test
    void encuentraConsumidorFinalEmpresaPorRazonSocialYPersonaPorNombreCompleto() {
        try (var em = emf.createEntityManager()) {
            var repository = new JpaRepositoryFactory(em).getRepository(ClienteElectronicoRepositorio.class);
            assertThat(repository.buscarParaVenta("222222222222")).extracting("identificacion").containsExactly("222222222222");
            assertThat(repository.buscarParaVenta("comercializadora")).extracting("identificacion").containsExactly("900123456");
            assertThat(repository.buscarParaVenta("maria elena")).extracting("identificacion").containsExactly("12345678");
            assertThat(repository.buscarParaVenta("consumidor final")).extracting("identificacion").containsExactly("222222222222");
        }
    }

    @Test
    void recuperaConsumidorAusenteSinDuplicarloNiReemplazarSusDatos() {
        try (var em = emf.createEntityManager()) {
            em.getTransaction().begin();
            var repository = new JpaRepositoryFactory(em).getRepository(ClienteElectronicoRepositorio.class);
            var service = new ClientesElectronicosService(repository, null);
            em.createNativeQuery("DELETE FROM clientes_electronicos WHERE tipo_identificacion='CC' AND identificacion='222222222222'").executeUpdate();
            var first = service.seleccionarConsumidorFinal();
            assertThat(first.direccion()).isNull();
            assertThat(service.seleccionarConsumidorFinal().id()).isEqualTo(first.id());
            em.createNativeQuery("UPDATE clientes_electronicos SET direccion='DIRECCION DEL CLIENTE', email='cliente@example.test' WHERE id=:id")
                    .setParameter("id", UUID.fromString(first.id())).executeUpdate();
            em.clear();
            var persisted = service.seleccionarConsumidorFinal();
            assertThat(persisted.id()).isEqualTo(first.id());
            assertThat(persisted.direccion()).isEqualTo("DIRECCION DEL CLIENTE");
            assertThat(persisted.email()).isEqualTo("cliente@example.test");
            em.getTransaction().rollback();
        }
    }
}
