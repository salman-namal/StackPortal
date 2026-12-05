package com.stackportal.controller.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/stock-imports")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
public class StockImportController {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final PurchaseOrderController orders;

    public StockImportController(@Qualifier("dynamicTenantDataSource") DataSource source, ObjectMapper mapper, PurchaseOrderController orders) {
        db = new JdbcTemplate(source);
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        this.mapper = mapper;
        this.orders = orders;
    }
    public record Row(@Min(2) int row, @NotBlank @Size(max=100) String category,
        @NotBlank @Size(max=100) String brand, @NotBlank @Size(max=160) String product,
        @NotBlank @Size(max=100) String model, @NotNull @Size(max=100) String variant,
        @NotNull @DecimalMin("0") @Digits(integer=12,fraction=2) BigDecimal price,
        @NotNull @DecimalMin("0") @Digits(integer=12,fraction=2) BigDecimal cost,
        @Min(1) @Max(1000) int quantity, @NotNull @Size(max=50) String sku,
        @NotNull @Size(max=50) String barcode, @NotBlank String tracking,@NotNull @Size(max=205) String identifiers) {}
    public record Batch(@NotNull UUID key,@NotBlank @Size(max=160) String supplier,
        @NotBlank @Size(max=160) String invoice,@NotNull LocalDate date,Long orderId,
        @NotEmpty @Size(max=1000) List<@Valid @NotNull Row> rows) {}

    @PostMapping("/preview")
    public Map<String,Object> preview(@Valid @RequestBody Batch batch) { return run(batch,true); }
    @PostMapping
    public Map<String,Object> confirm(@Valid @RequestBody Batch batch) { return run(batch,false); }

    private Map<String,Object> run(Batch batch, boolean preview) {
        TenantContext.requireTenantId();
        return tx.execute(status -> {
            if (preview) status.setRollbackOnly();
            String body=mapper.valueToTree(batch).toString();
            var saved=db.queryForList("""
                INSERT INTO stock_import(request_key,body,supplier,invoice,purchase_date)
                VALUES(?,?::jsonb,?,?,?) ON CONFLICT DO NOTHING RETURNING id
                """,Long.class,batch.key(),body,batch.supplier().trim(),batch.invoice().trim(),batch.date());
            if(saved.isEmpty()) {
                var prior=db.queryForList("SELECT order_id FROM stock_import WHERE request_key=? AND body=?::jsonb",Long.class,batch.key(),body);
                if(prior.isEmpty()) throw invalid("This supplier invoice or import key has already been used");
                return Map.of("orderId",prior.get(0),"units",batch.rows().stream().mapToInt(Row::quantity).sum());
            }
            long batchId=saved.get(0);
            Long order=batch.orderId();
            if(order!=null && db.queryForList("SELECT id FROM purchase_order WHERE id=? AND lower(supplier)=lower(?) FOR UPDATE",order,batch.supplier().trim()).isEmpty())
                throw invalid("Select a purchase order for this supplier");
            // Serialize catalog matching against manual product and variation inserts.
            db.execute("LOCK TABLE product,product_variant IN SHARE ROW EXCLUSIVE MODE");
            var groups=new LinkedHashMap<String,List<Row>>();
            int units=0;
            for(Row row:batch.rows()) {
                units+=row.quantity();
                if(units>1000) throw invalid("Import at most 1000 units at once");
                String barcode=resolve(row,order==null);
                groups.computeIfAbsent(barcode,ignored -> new ArrayList<>()).add(row);
            }
            if(groups.size()>100) throw invalid("Import at most 100 variations at once");
            var lines=new ArrayList<PurchaseOrderController.Line>();
            for(var group:groups.entrySet()) {
                var first=group.getValue().get(0);
                int qty=0;
                var identifiers=new ArrayList<String>();
                for(var row:group.getValue()) {
                    if(first.cost().compareTo(row.cost())!=0) throw problem(row,"Unit cost differs within the same variation");
                    qty+=row.quantity();
                    if(!row.identifiers().isBlank()) identifiers.add(row.identifiers());
                }
                lines.add(new PurchaseOrderController.Line(group.getKey(),qty,first.cost(),
                    new PurchaseOrderController.Items(UUID.randomUUID(),qty,identifiers)));
            }
            if(order==null) {
                // Post arrivals individually so errors identify the worksheet rows.
                var ordered=lines.stream().map(l -> new PurchaseOrderController.Line(l.barcode(),l.quantity(),l.cost(),null)).toList();
                order=(Long)orders.create(new PurchaseOrderController.Order(UUID.randomUUID(),batch.supplier(),ordered)).get("id");
            }
            for(var line:lines) {
                Row first=groups.get(line.barcode()).get(0);
                var ids=db.queryForList("""
                    SELECT l.id FROM purchase_order_line l JOIN product_variant v ON v.id=l.variant_id
                    WHERE order_id=? AND v.barcode=? AND unit_cost=?
                    """,Long.class,order,line.barcode(),line.cost());
                if(ids.size()!=1) throw problem(first,"Barcode or cost differs from the selected purchase order");
                for(var row:groups.get(line.barcode())) {
                    UUID key=UUID.randomUUID();
                    try {
                        orders.receive(order,ids.get(0),new PurchaseOrderController.Items(key,row.quantity(),
                            row.identifiers().isBlank()?List.of():List.of(row.identifiers())));
                    } catch(ApiException e) { throw problem(row,e.getMessage()); }
                    db.update("UPDATE purchase_arrival SET import_id=? WHERE request_key=?",batchId,key);
                }
            }
            db.update("UPDATE stock_import SET order_id=? WHERE id=?",order,batchId);
            return Map.of("orderId",order,"units",units,"variations",groups.size(),"rows",batch.rows().size());
        });
    }

    private String resolve(Row r,boolean allowCreate) {
        var cats=db.queryForList("SELECT id FROM category WHERE lower(name)=lower(?)",Long.class,r.category());
        if(cats.size()!=1) throw problem(r,"Unknown or ambiguous category");
        if(!r.tracking().equals(db.queryForObject("SELECT tracking_mode FROM category WHERE id=?",String.class,cats.get(0)))) throw problem(r,"Identifiers must match category tracking");
        var products=db.queryForList("""
            SELECT id,active FROM product WHERE primary_category_id=? AND lower(brand)=lower(?)
            AND lower(model)=lower(?) AND lower(name)=lower(?)
            """,cats.get(0),r.brand(),r.model(),r.product());
        if(products.size()>1 || (!products.isEmpty() && !Boolean.TRUE.equals(products.get(0).get("active"))))
            throw problem(r,"Ambiguous or archived product");
        long id;
        if(products.isEmpty()) {
            if(!allowCreate) throw problem(r,"Product missing from purchase order");
            id=db.queryForObject("INSERT INTO product(name,brand,model,primary_category_id) VALUES(?,?,?,?) RETURNING id",
                Long.class,r.product(),r.brand(),r.model(),cats.get(0));
            if(!r.variant().isBlank()) db.update("INSERT INTO product_variant(product_id,sku,barcode,cash_price) VALUES(?,?,?,?)",id,"SKU-"+id,"P"+id,r.price());
        } else id=(Long)products.get(0).get("id");
        var matches=db.queryForList("""
            SELECT sku,barcode,cash_price FROM product_variant WHERE product_id=? AND active
            AND lower(coalesce(attributes->>'option',''))=lower(?)
            """,id,r.variant());
        if(matches.size()>1) throw problem(r,"Ambiguous variation");
        if(!matches.isEmpty()) {
            var v=matches.get(0);
            if((!r.barcode().isBlank() && !r.barcode().equals(v.get("barcode"))) ||
               (!r.sku().isBlank() && !r.sku().equals(v.get("sku")))) throw problem(r,"SKU or barcode differs from catalog");
            return (String)v.get("barcode");
        }
        if(!allowCreate) throw problem(r,"Variation missing from purchase order");
        String code=r.variant().isBlank()?"P"+id:UUID.randomUUID().toString().replace("-","");
        String sku=r.sku().isBlank()?"SKU-"+(r.variant().isBlank()?id:code):r.sku();
        String barcode=r.barcode().isBlank()?code:r.barcode();
        int added=db.update("""
            INSERT INTO product_variant(product_id,attributes,sku,barcode,cash_price)
            VALUES(?,CASE WHEN ?='' THEN '{}'::jsonb ELSE jsonb_build_object('option',cast(? AS text)) END,?,?,?)
            ON CONFLICT DO NOTHING
            """,id,r.variant(),r.variant(),sku,barcode,r.price());
        if(added!=1) throw problem(r,"Duplicate SKU, barcode or variation");
        db.update("UPDATE product SET version=version+1 WHERE id=?",id);
        return barcode;
    }
    private static ApiException problem(Row row,String msg) { return invalid("Row "+row.row()+": "+msg); }
    private static ApiException invalid(String msg) { return new ApiException(msg,HttpStatus.BAD_REQUEST); }
}
