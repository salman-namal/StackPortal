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
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@Testcontainers(disabledWithoutDocker=true)
class StockImportFlowTest {
    @Container static final PostgreSQLContainer<?> pg=new PostgreSQLContainer<>("postgres:16-alpine");
    @Test void importsDeliveriesAndOutstandingOrders(){verify(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());}
    static StockImportController.Row phone(int n,String imei) {
        return new StockImportController.Row(n,"Phone","Samsung","Galaxy","A15","Black",BigDecimal.TEN,
            BigDecimal.ONE,1,"","A15-B","IMEI",imei);
    }
    static StockImportController.Batch batch(String invoice,Long order,StockImportController.Row... rows){
        return new StockImportController.Batch(UUID.randomUUID(),"Iqbal Store",invoice,LocalDate.of(2026,12,5),order,List.of(rows));
    }
    static void verify(String url,String user,String password){
        var source=new DriverManagerDataSource(url,user,password);
        Flyway.configure().dataSource(source).locations("classpath:db/migration/tenant").load().migrate();
        var db=new JdbcTemplate(source);
        var mapper=new ObjectMapper().findAndRegisterModules();
        var orders=new PurchaseOrderController(source,mapper);
        var api=new StockImportController(source,mapper,orders);
        TenantContext.setTenantId(1L);
        try {
            var first=batch("LH-1",null,phone(2,"012345678901234"));
            assertThat(api.preview(first).get("units")).isEqualTo(1);
            assertThat(db.queryForObject("SELECT count(*) FROM product",Integer.class)).isZero();
            long id=(Long)api.confirm(first).get("orderId");
            assertThat(api.confirm(first).get("orderId")).isEqualTo(id);
            assertThat(orders.detail(id).get("status")).isEqualTo("Complete");
            assertThatThrownBy(()->api.confirm(batch("lh-1",null,phone(2,"012345678901235")))).isInstanceOf(ApiException.class);
            var pending=new PurchaseOrderController.Order(UUID.randomUUID(),"Iqbal Store",List.of(
                new PurchaseOrderController.Line("A15-B",2,BigDecimal.ONE,null)));
            long po=(Long)orders.create(pending).get("id");
            assertThatThrownBy(()->api.confirm(batch("LH-2",po,phone(2,"012345678901235"),phone(3,"012345678901234"))))
                .hasMessageContaining("Row 3");
            assertThat(orders.detail(po).get("status")).isEqualTo("Ordered");
            var delivery=batch("LH-2",po,phone(2,"012345678901235"));
            api.preview(delivery);
            api.confirm(delivery);
            assertThat(orders.detail(po).get("status")).isEqualTo("Partial");
            assertThat(db.queryForObject("SELECT count(*) FROM stock_unit u JOIN purchase_arrival a ON a.id=u.arrival_id JOIN stock_import i ON i.id=a.import_id WHERE i.supplier='Iqbal Store'",Integer.class)).isEqualTo(2);
        } finally {TenantContext.clear();}
    }
}
