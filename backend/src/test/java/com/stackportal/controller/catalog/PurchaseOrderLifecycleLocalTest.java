package com.stackportal.controller.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="PO_TEST_URL", matches=".+")
class PurchaseOrderLifecycleLocalTest {
    @Test void separateOrdersFollowTheLifecycle() throws Exception {
        String schema="po_test_"+UUID.randomUUID().toString().replace("-", "");
        String url=System.getenv("PO_TEST_URL"), user=System.getenv("PO_TEST_USER"), password=System.getenv("PO_TEST_PASSWORD");
        var admin=new JdbcTemplate(new DriverManagerDataSource(url,user,password));
        admin.execute("CREATE SCHEMA "+schema);
        try {
            String scopedUrl=url+(url.contains("?")?"&":"?")+"currentSchema="+schema;
            var source=new DriverManagerDataSource(scopedUrl,user,password);
            Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).locations("classpath:db/migration/tenant").load().migrate();
            var db=new JdbcTemplate(source);
            db.update("INSERT INTO users(name,email,username,password,active,email_verified) VALUES ('User A','person@example.test','person','hash',true,true)");
            assertThatThrownBy(()->db.update("INSERT INTO users(name,email,username,password,active,email_verified) VALUES ('User B','PERSON@example.test','other','hash',true,true)")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThatThrownBy(()->db.update("INSERT INTO users(name,email,username,password,active,email_verified) VALUES ('User B','other@example.test','PERSON','hash',true,true)")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(db.queryForObject("SELECT credential_version FROM users WHERE username='person'",Long.class)).isZero();
            db.update("INSERT INTO product(name,short_name,brand,model,primary_category_id) SELECT 'Test product','Test product','Test','Test',id FROM category WHERE name='Phone'");
            db.update("INSERT INTO product_variant(product_id,sku,barcode,cash_price,unit_id) SELECT id,'test-sku','test-barcode',100,(SELECT id FROM unit WHERE is_default) FROM product WHERE name='Test product'");
            db.update("INSERT INTO product(name,short_name,brand,model,primary_category_id) SELECT 'Second test product','Second','Test','Second',id FROM category WHERE name='Phone'");
            db.update("INSERT INTO product_variant(product_id,sku,barcode,cash_price,unit_id) SELECT id,'second-sku','second-barcode',100,(SELECT id FROM unit WHERE is_default) FROM product WHERE name='Second test product'");
            var api=new PurchaseOrderController(source,new ObjectMapper());
            TenantContext.setTenantId(1L);
            long draft=id(api.create(order("DRAFT",2)));
            assertThatThrownBy(()->api.cancel(draft,null)).isInstanceOf(ApiException.class);
            assertThatThrownBy(()->api.complete(draft)).isInstanceOf(ApiException.class);
            assertThat(api.place(draft).get("status")).isEqualTo("ORDERED");
            assertThatThrownBy(()->api.place(draft)).isInstanceOf(ApiException.class);
            long line=db.queryForObject("SELECT id FROM purchase_order_line WHERE order_id=?",Long.class,draft);
            assertThat(api.receive(draft,line,arrival("123456789012301")).get("status")).isEqualTo("PARTIALLY_RECEIVED");
            assertThatThrownBy(()->api.cancel(draft,null)).isInstanceOf(ApiException.class);
            assertThat(api.receive(draft,line,arrival("123456789012302")).get("status")).isEqualTo("RECEIVED");
            assertThat(api.complete(draft).get("status")).isEqualTo("COMPLETED");
            assertThat(db.queryForObject("SELECT count(*) FROM stock_movement WHERE purchase_order_id=?",Integer.class,draft)).isEqualTo(1);
            assertThatThrownBy(()->api.complete(draft)).isInstanceOf(ApiException.class);
            long cancel=id(api.create(order("ORDERED",1)));
            assertThatThrownBy(()->api.delete(cancel)).isInstanceOf(ApiException.class);
            assertThat(api.cancel(cancel,null).get("status")).isEqualTo("CANCELLED");
            long delete=id(api.create(order("DRAFT",1)));
            assertThat(api.delete(delete).get("action")).isEqualTo("deleted");
            long direct=id(api.create(order("ORDERED",1)));
            long directLine=db.queryForObject("SELECT id FROM purchase_order_line WHERE order_id=?",Long.class,direct);
            assertThat(api.receive(direct,directLine,arrival("123456789012303")).get("status")).isEqualTo("RECEIVED");
            long partial=id(api.create(new PurchaseOrderController.Order(UUID.randomUUID(),"Test supplier",null,null,"","ORDERED","PERCENTAGE",BigDecimal.ZERO,"No tax",BigDecimal.ZERO,List.of(new PurchaseOrderController.Line("test-barcode",2,BigDecimal.TEN,null),new PurchaseOrderController.Line("second-barcode",1,BigDecimal.TEN,null)))));
            long partialLine=db.queryForObject("SELECT l.id FROM purchase_order_line l JOIN product_variant v ON v.id=l.variant_id WHERE l.order_id=? AND v.barcode='test-barcode'",Long.class,partial);
            assertThat(api.receive(partial,partialLine,arrival("123456789012304")).get("status")).isEqualTo("PARTIALLY_RECEIVED");
            assertThat(db.queryForObject("SELECT count(*) FROM stock_unit u JOIN purchase_arrival a ON a.id=u.arrival_id JOIN purchase_order_line l ON l.id=a.line_id WHERE l.order_id=? AND u.status='AVAILABLE'",Integer.class,partial)).isZero();
            assertThat(db.queryForObject("SELECT count(*) FROM stock_movement WHERE purchase_order_id=?",Integer.class,partial)).isZero();
            assertThat(api.complete(partial).get("status")).isEqualTo("COMPLETED");
            assertThat(db.queryForObject("SELECT sum(quantity) FROM stock_movement WHERE purchase_order_id=?",Integer.class,partial)).isEqualTo(1);
            assertThat(db.queryForObject("SELECT count(*) FROM stock_unit u JOIN purchase_arrival a ON a.id=u.arrival_id JOIN purchase_order_line l ON l.id=a.line_id WHERE l.order_id=? AND u.status='AVAILABLE'",Integer.class,partial)).isEqualTo(1);
            assertThatThrownBy(()->api.receive(partial,partialLine,arrival("123456789012305"))).isInstanceOf(ApiException.class);
            assertThatThrownBy(()->api.complete(partial)).isInstanceOf(ApiException.class);
            long bulk=id(api.create(new PurchaseOrderController.Order(UUID.randomUUID(),"Test supplier",null,null,"","ORDERED","PERCENTAGE",BigDecimal.ZERO,"No tax",BigDecimal.ZERO,List.of(new PurchaseOrderController.Line("test-barcode",1,BigDecimal.TEN,null),new PurchaseOrderController.Line("second-barcode",1,BigDecimal.TEN,null)))));
            var bulkLines=db.queryForList("SELECT id FROM purchase_order_line WHERE order_id=? ORDER BY id",Long.class,bulk);
            var invalidBulk=new PurchaseOrderController.BulkArrival(List.of(new PurchaseOrderController.BulkArrivalLine(bulkLines.get(0),arrival("123456789012306")),new PurchaseOrderController.BulkArrivalLine(bulkLines.get(1),arrival("123456789012306"))));
            assertThatThrownBy(()->api.receiveAll(bulk,invalidBulk)).isInstanceOf(ApiException.class);
            assertThat(db.queryForObject("SELECT sum(received) FROM purchase_order_line WHERE order_id=?",Integer.class,bulk)).isZero();
            var validBulk=new PurchaseOrderController.BulkArrival(List.of(new PurchaseOrderController.BulkArrivalLine(bulkLines.get(0),arrival("123456789012306")),new PurchaseOrderController.BulkArrivalLine(bulkLines.get(1),arrival("123456789012307"))));
            assertThat(api.receiveAll(bulk,validBulk).get("status")).isEqualTo("RECEIVED");
            assertThat(db.queryForObject("SELECT count(*) FROM stock_movement WHERE purchase_order_id=?",Integer.class,bulk)).isZero();
            var archive=api.downloadMany(new PurchaseOrderController.BulkDownload(List.of(partial,bulk)));
            try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(archive.getBody()))){int count=0;while(zip.getNextEntry()!=null){assertThat(zip.readNBytes(4)).isEqualTo(new byte[]{37,80,68,70});count++;}assertThat(count).isEqualTo(2);}catch(java.io.IOException e){throw new RuntimeException(e);}
            var inventory=new InventoryController(source);
            long variant=db.queryForObject("SELECT id FROM product_variant WHERE barcode='test-barcode'",Long.class);
            var available=db.queryForList("SELECT id FROM stock_unit WHERE variant_id=? AND status='AVAILABLE' ORDER BY id",Long.class,variant);
            var key=UUID.randomUUID();
            var adjustment=new InventoryController.Adjustment(key,"DAMAGED",variant,1,"Damaged in storage",List.of(available.get(0)));
            var adjusted=inventory.create(adjustment,()->"inventory-tester");
            assertThat(adjusted.get("type")).isEqualTo("DAMAGED");
            assertThat(db.queryForObject("SELECT status FROM stock_unit WHERE id=?",String.class,available.get(0))).isEqualTo("DAMAGED");
            assertThat(db.queryForObject("SELECT count(*) FROM inventory_adjustment_unit WHERE adjustment_id=?",Integer.class,adjusted.get("id"))).isEqualTo(1);
            assertThatThrownBy(()->inventory.create(adjustment,()->"inventory-tester")).isInstanceOf(ApiException.class);
            assertThatThrownBy(()->inventory.create(new InventoryController.Adjustment(UUID.randomUUID(),"LOST",variant,1,"Lost",List.of(available.get(0))),()->"inventory-tester")).isInstanceOf(ApiException.class);
            assertThat(db.queryForObject("SELECT count(*) FROM inventory_adjustment",Integer.class)).isEqualTo(1);
            assertThat(inventory.reverse(((Number)adjusted.get("id")).longValue(),new InventoryController.Reversal("Entered in error"),()->"inventory-tester").get("reversed")).isEqualTo(true);
            assertThat(db.queryForObject("SELECT status FROM stock_unit WHERE id=?",String.class,available.get(0))).isEqualTo("AVAILABLE");
            assertThatThrownBy(()->inventory.reverse(((Number)adjusted.get("id")).longValue(),new InventoryController.Reversal("Again"),()->"inventory-tester")).isInstanceOf(ApiException.class);
            assertThat(inventory.dashboard()).containsKeys("counts","recentAdjustments","outOfStockItems");
            db.update("INSERT INTO category(name,tracking_mode) VALUES('Bulk test','QUANTITY')");
            db.update("INSERT INTO product(name,short_name,brand,model,primary_category_id) SELECT 'Bulk test product','Bulk','Test','Bulk',id FROM category WHERE name='Bulk test'");
            db.update("INSERT INTO product_variant(product_id,sku,barcode,cash_price,unit_id) SELECT id,'bulk-sku','bulk-barcode',10,(SELECT id FROM unit WHERE is_default) FROM product WHERE name='Bulk test product'");
            long bulkProduct=id(api.create(new PurchaseOrderController.Order(UUID.randomUUID(),"Test supplier",List.of(new PurchaseOrderController.Line("bulk-barcode",3,BigDecimal.TEN,null)))));
            long bulkProductLine=db.queryForObject("SELECT id FROM purchase_order_line WHERE order_id=?",Long.class,bulkProduct);
            api.receive(bulkProduct,bulkProductLine,new PurchaseOrderController.Items(UUID.randomUUID(),3,List.of()));api.complete(bulkProduct);
            long bulkVariant=db.queryForObject("SELECT id FROM product_variant WHERE barcode='bulk-barcode'",Long.class);
            inventory.create(new InventoryController.Adjustment(UUID.randomUUID(),"SUPPLIER_RETURN",bulkVariant,2,"Return",List.of()),()->"inventory-tester");
            assertThat(db.queryForObject("SELECT count(*) FROM stock_unit WHERE variant_id=? AND status='AVAILABLE'",Integer.class,bulkVariant)).isEqualTo(1);
            assertThatThrownBy(()->inventory.create(new InventoryController.Adjustment(UUID.randomUUID(),"LOST",bulkVariant,2,"Lost",List.of()),()->"inventory-tester")).isInstanceOf(ApiException.class);
            assertThat(db.queryForObject("SELECT count(*) FROM stock_unit WHERE variant_id=? AND status='AVAILABLE'",Integer.class,bulkVariant)).isEqualTo(1);
        } finally {
            TenantContext.clear();
            admin.execute("DROP SCHEMA "+schema+" CASCADE");
        }
    }
    private static long id(java.util.Map<String,Object> order){return ((Number)order.get("id")).longValue();}
    private static PurchaseOrderController.Order order(String status,int qty){return new PurchaseOrderController.Order(UUID.randomUUID(),"Test supplier",null,null,"",status,"PERCENTAGE",BigDecimal.ZERO,"No tax",BigDecimal.ZERO,List.of(new PurchaseOrderController.Line("test-barcode",qty,BigDecimal.TEN,null)));}
    private static PurchaseOrderController.Items arrival(String identifier){return new PurchaseOrderController.Items(UUID.randomUUID(),1,List.of(identifier));}
}
