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

                long category = ((Number) api.addCategory(new DirectoryController.Category("Test Category", "Category description")).get("id")).longValue();
                assertThat(api.category(category).get("code")).isEqualTo("CAT-" + String.format("%06d", category));
                assertThat(db.queryForObject("SELECT tracking_mode FROM category WHERE id=?", String.class, category)).isEqualTo("QUANTITY");
                api.editCategory(category, new DirectoryController.Category("Updated Category", "Updated description"));
                assertThat(db.queryForObject("SELECT description FROM category WHERE id=?", String.class, category)).isEqualTo("Updated description");
                assertThat(db.queryForObject("SELECT tracking_mode FROM category WHERE id=?", String.class, category)).isEqualTo("QUANTITY");
                assertThat(db.queryForObject("SELECT tracking_mode FROM category WHERE name='Phone'", String.class)).isEqualTo("IMEI");
                db.update("INSERT INTO product(name,brand,model,primary_category_id) VALUES(?,?,?,?)", "Category product", "Brand", "Model", category);
                long product = db.queryForObject("SELECT id FROM product WHERE name='Category product'", Long.class);
                db.update("INSERT INTO product_variant(product_id,sku,barcode,cash_price) VALUES(?,?,?,?)", product, "cat-test-sku", "cat-test-barcode", 1);
                assertThat(api.category(category).get("productCount")).isEqualTo(1L);
                var products = new ProductController(source).list("", 0, 10, category, "id", "desc");
                assertThat((List<?>) products.get("rows")).hasSize(1);
                assertThat(api.categoryOptions()).extracting(option -> option.get("id")).contains(category);
                long freeCategoryOne = ((Number) api.addCategory(new DirectoryController.Category("Free One", "")).get("id")).longValue();
                long freeCategoryTwo = ((Number) api.addCategory(new DirectoryController.Category("Free Two", "")).get("id")).longValue();
                api.removeCategories(new DirectoryController.CategoryIds(List.of(freeCategoryOne, freeCategoryTwo)));
                assertThat(db.queryForObject("SELECT count(*) FROM category WHERE id IN (?,?)", Integer.class, freeCategoryOne, freeCategoryTwo)).isZero();
                assertThatThrownBy(() -> api.removeCategories(new DirectoryController.CategoryIds(List.of(category, 1L))))
                    .isInstanceOf(ApiException.class).hasMessageContaining("Updated Category");
                assertThat(db.queryForObject("SELECT count(*) FROM product WHERE id=?", Integer.class, product)).isEqualTo(1);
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
