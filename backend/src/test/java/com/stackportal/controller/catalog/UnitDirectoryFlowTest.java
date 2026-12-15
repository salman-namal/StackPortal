package com.stackportal.controller.catalog;

import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class UnitDirectoryFlowTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void seedsDefaultUnitAndMaintainsTenantUnits() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration/tenant").load().migrate();
        Flyway.configure().dataSource(source).locations("classpath:db/migration/tenant").load().migrate();
        var db = new JdbcTemplate(source);
        var api = new DirectoryController(source);
        TenantContext.setTenantId(1L);
        try {
            assertThat(db.queryForObject("SELECT count(*) FROM unit WHERE lower(name)='piece'", Integer.class)).isEqualTo(1);
            long piece = db.queryForObject("SELECT id FROM unit WHERE lower(name)='piece'", Long.class);
            assertThatThrownBy(() -> api.removeUnit(piece)).isInstanceOf(ApiException.class).hasMessageContaining("default unit");

            assertThat(api.unit(piece)).containsEntry("shortCode", "pcs");
            long box = ((Number) api.addUnit(new DirectoryController.Unit("Box", "Storage box")).get("id")).longValue();
            assertThat(api.unit(box)).containsEntry("name", "Box").containsEntry("description", "Storage box").containsEntry("shortCode", "UNT-" + String.format("%06d", box));
            assertThatThrownBy(() -> api.addUnit(new DirectoryController.Unit("BOX", ""))).isInstanceOf(ApiException.class).hasMessage("Unit name already exists");
            api.editUnit(box, new DirectoryController.Unit("Carton", "Storage carton"));
            assertThat(api.units("cart", 0, 10).get("total")).isEqualTo(1L);
            db.execute("CREATE TABLE unit_usage (unit_id BIGINT NOT NULL REFERENCES unit)");
            db.update("INSERT INTO unit_usage(unit_id) VALUES(?)", box);
            assertThatThrownBy(() -> api.removeUnit(box)).isInstanceOf(ApiException.class).hasMessage("Units in use cannot be deleted.");
            db.update("DELETE FROM unit_usage WHERE unit_id=?", box);
            api.removeUnits(new DirectoryController.UnitIds(List.of(box)));
            assertThat(db.queryForObject("SELECT count(*) FROM unit WHERE id=?", Integer.class, box)).isZero();
        } finally { TenantContext.clear(); }
    }
}
