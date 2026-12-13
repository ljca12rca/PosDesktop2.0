package com.posdesktop.pos.clientes.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

@EnabledIfSystemProperty(named = "pos.test.jdbc-url", matches = ".+")
class SeparadosContactosPostgresTest {
    @Test
    void agregarCorreoConservaTelefonoYDatosExistentesYPermiteRepetirLaMigracion() {
        String url = System.getProperty("pos.test.jdbc-url");
        var source = new DriverManagerDataSource(url, System.getProperty("pos.test.jdbc-user"), System.getProperty("pos.test.jdbc-password"));
        var admin = new JdbcTemplate(source);
        String schema = "contactos_test_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE SCHEMA " + schema);
        try {
            var isolated = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema,
                    System.getProperty("pos.test.jdbc-user"), System.getProperty("pos.test.jdbc-password"));
            var jdbc = new JdbcTemplate(isolated);
            jdbc.execute("CREATE TABLE separados (telefono_cliente VARCHAR(40))");
            jdbc.update("INSERT INTO separados VALUES ('3001234567')");
            var migration = new ResourceDatabasePopulator(new ClassPathResource("db/migration/V25__correo_cliente_separados.sql"));
            migration.execute(isolated);
            assertThat(jdbc.queryForObject("SELECT telefono_cliente FROM separados", String.class)).isEqualTo("3001234567");
            assertThat(jdbc.queryForObject("SELECT correo_cliente FROM separados", String.class)).isNull();
            jdbc.update("UPDATE separados SET correo_cliente='cliente@example.test'");
            migration.execute(isolated);
            assertThat(jdbc.queryForObject("SELECT correo_cliente FROM separados", String.class)).isEqualTo("cliente@example.test");
        } finally {
            admin.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }
}
