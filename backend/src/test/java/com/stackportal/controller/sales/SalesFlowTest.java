package com.stackportal.controller.sales;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;

@Testcontainers(disabledWithoutDocker=true)
public class SalesFlowTest {
 @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16-alpine");
 @Test void saleIsAtomicAndIdempotent(){verify(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());}
 public static void verify(String url,String username,String password){
  var source=new DriverManagerDataSource(url,username,password);Flyway.configure().dataSource(source).locations("classpath:db/migration/tenant").load().migrate();var db=new JdbcTemplate(source);var api=new SalesController(source,new ObjectMapper());TenantContext.setTenantId(1L);
  try {
   long category=db.queryForObject("INSERT INTO category(name,tracking_mode) VALUES('Sales test','QUANTITY') RETURNING id",Long.class);
   long product=db.queryForObject("INSERT INTO product(name,short_name,brand,model,primary_category_id) VALUES('Sale product','Sale','Brand','Model',?) RETURNING id",Long.class,category);
   long variant=db.queryForObject("INSERT INTO product_variant(product_id,sku,barcode,cash_price,unit_id) VALUES(?,'sale-sku','sale-barcode',100,(SELECT id FROM unit WHERE is_default LIMIT 1)) RETURNING id",Long.class,product);
   long purchase=db.queryForObject("INSERT INTO purchase_order(supplier,request_key,request_body,status,po_number) VALUES('Test',?,'{}'::jsonb,'DRAFT','TEST-SALES') RETURNING id",Long.class,UUID.randomUUID());
   long line=db.queryForObject("INSERT INTO purchase_order_line(order_id,variant_id,description,tracking_mode,quantity,unit_cost) VALUES(?,?,'Test','QUANTITY',2,50) RETURNING id",Long.class,purchase,variant);
   long arrival=db.queryForObject("INSERT INTO purchase_arrival(line_id,request_key,request_body,quantity) VALUES(?,?,'{}'::jsonb,2) RETURNING id",Long.class,line,UUID.randomUUID());
   db.update("INSERT INTO stock_unit(arrival_id,variant_id,status) VALUES(?,?,'AVAILABLE'),(?,?,'AVAILABLE')",arrival,variant,arrival,variant);
   var sale=new SalesController.Sale(UUID.randomUUID(),"INDIVIDUAL","03001234567","Test Customer",new BigDecimal("10.00"),new BigDecimal("200.00"),"",List.of(new SalesController.Line(variant,2,List.of())));
   var result=api.create(sale,()->"cashier");assertThat(result.get("total")).isEqualTo(new BigDecimal("190.00"));assertThat(api.create(sale,()->"cashier").get("id")).isEqualTo(result.get("id"));assertThat(db.queryForObject("SELECT count(*) FROM stock_unit WHERE status='SOLD'",Integer.class)).isEqualTo(2);assertThat(db.queryForObject("SELECT count(*) FROM customer WHERE mobile='923001234567'",Integer.class)).isEqualTo(1);
   var fail=new SalesController.Sale(UUID.randomUUID(),"INDIVIDUAL","03001234568","Rollback",BigDecimal.ZERO,new BigDecimal("100.00"),"",List.of(new SalesController.Line(variant,1,List.of())));
   assertThatThrownBy(()->api.create(fail,()->"cashier")).isInstanceOf(ApiException.class);assertThat(db.queryForObject("SELECT count(*) FROM customer WHERE mobile='923001234568'",Integer.class)).isZero();
  }finally{TenantContext.clear();}
 }
}
