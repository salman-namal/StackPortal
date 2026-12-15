package com.stackportal.controller.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class PurchaseOrderFlowTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void ordersAndArrivalsUpdateStockExactlyOnce() {
        verifyFlow(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
    }

    static void verifyFlow(String url,String username,String password) {
        var source = new DriverManagerDataSource(url,username,password);
        Flyway.configure().dataSource(source).locations("classpath:db/migration/tenant").load().migrate();
        var db = new JdbcTemplate(source);
        var api = new PurchaseOrderController(source,new ObjectMapper());
        TenantContext.setTenantId(1L);
        try {
            db.update("INSERT INTO product(name,brand,model,primary_category_id) SELECT 'Demo','Brand','Phone',id FROM category WHERE name='Phone'");
            db.update("INSERT INTO product_variant(product_id,sku,barcode,cash_price) SELECT id,'sku-test','phone-test',100 FROM product WHERE name='Demo'");
            var order = new PurchaseOrderController.Order(UUID.randomUUID(),"Supplier",List.of(
                    new PurchaseOrderController.Line("phone-test",5,BigDecimal.TEN,null)));
            long id = (Long) api.create(order).get("id");
            assertThat(api.create(order).get("id")).isEqualTo(id);
            long line = db.queryForObject("SELECT id FROM purchase_order_line WHERE order_id=?",Long.class,id);
            assertThat(count(db)).isZero();
            var first = arrival("123456789000001,123456789000006","123456789000002","123456789000003");
            assertThat(api.receive(id,line,first).get("status")).isEqualTo("Partial");
            assertThat(db.queryForObject("SELECT count(*) FROM stock_unit WHERE status='AVAILABLE'", Integer.class)).isEqualTo(3);
            assertThat(db.queryForObject("SELECT quantity-received FROM purchase_order_line WHERE id=?", Integer.class, line)).isEqualTo(2);
            api.receive(id,line,first);
            assertThat(count(db)).isEqualTo(3);
            assertThatThrownBy(()->api.receive(id,line,arrival("123456789000004","123456789000006"))).isInstanceOf(ApiException.class);
            assertThatThrownBy(()->api.receive(id,line,arrival("1","2","3"))).isInstanceOf(ApiException.class);
            assertThat(count(db)).isEqualTo(3);
            assertThat(api.receive(id,line,arrival("123456789000004","123456789000005")).get("status")).isEqualTo("Complete");
            var spot = new PurchaseOrderController.Order(UUID.randomUUID(),"Shop",List.of(
                    new PurchaseOrderController.Line("phone-test",1,BigDecimal.ONE,arrival("123456789000007"))));
            assertThat(api.create(spot).get("status")).isEqualTo("Complete");
            api.create(spot);
            assertThat(count(db)).isEqualTo(6);
        } finally {
            TenantContext.clear();
        }
    }

    private static PurchaseOrderController.Items arrival(String... ids) {
        return new PurchaseOrderController.Items(UUID.randomUUID(),ids.length,List.of(ids));
    }

    private static int count(JdbcTemplate db) {
        return db.queryForObject("SELECT count(*) FROM stock_unit",Integer.class);
    }
}
