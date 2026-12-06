package com.stackportal.controller.catalog;

import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs supplier-store rules against a temporary local tenant database. */
@EnabledIfSystemProperty(named = "supplier.disposable.masterUrl", matches = ".+")
class DisposableSupplierStoresFlowTest {
    @Test
    void normalizedPhonesAndBulkDeleteRules() throws Exception {
        String masterUrl = System.getProperty("supplier.disposable.masterUrl");
        String username = System.getProperty("supplier.disposable.username");
        String password = System.getProperty("supplier.disposable.password");
        String database = "supplier_stores_test_" + UUID.randomUUID().toString().replace("-", "");
        try (var master = DriverManager.getConnection(masterUrl, username, password)) {
            master.createStatement().execute("CREATE DATABASE " + database);
        }
        try {
            var source = new DriverManagerDataSource(databaseUrl(masterUrl, database), username, password);
            Flyway.configure().dataSource(source).locations("classpath:db/migration/tenant").load().migrate();
            var db = new JdbcTemplate(source);
            var api = new DirectoryController(source);
            TenantContext.setTenantId(1L);
            try {
                long linked = ((Number) api.addStore(store("Linked", "03001234567")).get("id")).longValue();
                assertThatThrownBy(() -> api.addStore(store("Duplicate", "+923001234567")))
                    .isInstanceOf(ApiException.class).hasMessage("Primary phone already belongs to another supplier store");
                assertThat(api.editStore(linked, store("Linked", "+923001234567")).get("id")).isEqualTo(linked);
                long free = ((Number) api.addStore(store("Free", "03001234568")).get("id")).longValue();
                db.update("INSERT INTO purchase_order(supplier,request_key,request_body) VALUES(?,?,CAST(? AS jsonb))", "Linked", UUID.randomUUID(), "{}");
                assertThatThrownBy(() -> api.removeStores(new DirectoryController.StoreIds(List.of(linked, free))))
                    .isInstanceOf(ApiException.class).hasMessageContaining("linked to purchase orders");
                assertThat(db.queryForObject("SELECT count(*) FROM supplier_store", Integer.class)).isEqualTo(2);
                api.removeStore(free);
                assertThat(db.queryForObject("SELECT count(*) FROM supplier_store", Integer.class)).isEqualTo(1);
            } finally {
                TenantContext.clear();
            }
        } finally {
            try (var master = DriverManager.getConnection(masterUrl, username, password)) {
                master.createStatement().execute("DROP DATABASE IF EXISTS " + database);
            }
        }
    }

    private static DirectoryController.Store store(String name, String phone) {
        return new DirectoryController.Store(name, phone, "Lahore", "Test address", "", "", "", "", "", "", "", "", "", "");
    }

    private static String databaseUrl(String masterUrl, String database) {
        int query = masterUrl.indexOf('?');
        String suffix = query < 0 ? "" : masterUrl.substring(query);
        String base = query < 0 ? masterUrl : masterUrl.substring(0, query);
        return base.substring(0, base.lastIndexOf('/') + 1) + database + suffix;
    }
}
