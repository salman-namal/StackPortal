package com.stackportal.controller.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/purchase-orders")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
public class PurchaseOrderController {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private static final String SUMMARY = """
        SELECT o.id,o.supplier,o.ordered_at AS "orderedAt",sum(l.quantity) AS ordered,
               sum(l.received) AS received,sum(l.quantity*l.unit_cost) AS total,
               CASE WHEN sum(l.received)=0 THEN 'Ordered'
                    WHEN sum(l.received)=sum(l.quantity) THEN 'Complete' ELSE 'Partial' END AS status
        FROM purchase_order o JOIN purchase_order_line l ON l.order_id=o.id
        """;
    private static final String VARIANT = """
        SELECT v.id,v.barcode,concat_ws(' · ',p.name,v.attributes->>'option') AS description,
               c.tracking_mode AS "mode"
        FROM product_variant v JOIN product p ON p.id=v.product_id JOIN category c ON c.id=p.primary_category_id
        WHERE v.active AND p.active AND v.barcode=?
        """;
    public PurchaseOrderController(@Qualifier("dynamicTenantDataSource") DataSource source, ObjectMapper mapper) {
        db = new JdbcTemplate(source);
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        this.mapper = mapper;
    }

    public record Items(@NotNull UUID key, @Min(1) @Max(1000) int quantity,
                        @NotNull @Size(max=1000) List<@NotNull @Size(max=205) String> identifiers) {}
    public record Line(@NotBlank String barcode, @Min(1) @Max(1000) int quantity,
                       @NotNull @DecimalMin("0") @Digits(integer=12,fraction=2) BigDecimal cost,
                       @Valid Items arrival) {}
    public record Order(@NotNull UUID key, @NotBlank @Size(max=160) String supplier,
                        @NotEmpty @Size(max=100) List<@Valid @NotNull Line> lines) {}

    @GetMapping("/variant")
    public Map<String,Object> variant(@RequestParam String barcode) {
        TenantContext.requireTenantId();
        var rows = db.queryForList(VARIANT, barcode.trim());
        if (rows.isEmpty()) throw new ApiException("Unknown or archived barcode", HttpStatus.NOT_FOUND);
        return rows.get(0);
    }

    @GetMapping
    public List<Map<String,Object>> list() {
        TenantContext.requireTenantId();
        return db.queryForList(SUMMARY + " GROUP BY o.id ORDER BY o.id DESC");
    }

    @GetMapping("/{id}")
    public Map<String,Object> detail(@PathVariable long id) {
        TenantContext.requireTenantId();
        var rows = db.queryForList(SUMMARY + " WHERE o.id=? GROUP BY o.id", id);
        if (rows.isEmpty()) throw new ApiException("Purchase order not found", HttpStatus.NOT_FOUND);
        var result = rows.get(0);
        result.put("lines", db.queryForList("""
            SELECT l.id,l.description,l.tracking_mode AS mode,v.barcode,l.quantity,l.received,l.unit_cost AS cost
            FROM purchase_order_line l JOIN product_variant v ON v.id=l.variant_id
            WHERE l.order_id=? ORDER BY l.id
            """, id));
        result.put("invoices",db.queryForList("SELECT invoice,purchase_date AS date FROM stock_import WHERE order_id=? ORDER BY id",id));
        return result;
    }

    @PostMapping
    public Map<String,Object> create(@Valid @RequestBody Order order) {
        TenantContext.requireTenantId();
        return tx.execute(status -> {
            var matchingStores = db.queryForList("SELECT active FROM supplier_store WHERE lower(name)=lower(?)", Boolean.class, order.supplier().trim());
            if (!matchingStores.isEmpty() && !Boolean.TRUE.equals(matchingStores.get(0)))
                throw conflict("This supplier store is inactive and cannot be selected for a new purchase order");
            String body = mapper.valueToTree(order).toString();
            var ids = db.queryForList("""
                INSERT INTO purchase_order(supplier,request_key,request_body) VALUES(?,?,?::jsonb)
                ON CONFLICT(request_key) DO NOTHING RETURNING id
                """, Long.class, order.supplier().trim(), order.key(), body);
            if (ids.isEmpty()) {
                var previous = db.queryForList("SELECT id FROM purchase_order WHERE request_key=? AND request_body=?::jsonb",
                        Long.class, order.key(), body);
                if (previous.isEmpty()) throw conflict("This request was already saved with different values");
                return detail(previous.get(0));
            }
            long id = ids.get(0);
            var variants = new HashSet<Long>();
            for (var line : order.lines()) {
                var variant = variant(line.barcode());
                long variantId = (Long)variant.get("id");
                if (!variants.add(variantId)) throw conflict("Combine duplicate variants into one order line");
                long lineId = db.queryForObject("""
                    INSERT INTO purchase_order_line(order_id,variant_id,description,tracking_mode,quantity,unit_cost)
                    VALUES(?,?,?,?,?,?) RETURNING id
                    """, Long.class, id,variantId,variant.get("description"),variant.get("mode"),line.quantity(),line.cost());
                if (line.arrival()!=null) post(id,lineId,line.arrival());
            }
            return detail(id);
        });
    }

    @PostMapping("/{id}/lines/{lineId}/arrivals")
    public Map<String,Object> receive(@PathVariable long id,@PathVariable long lineId,@Valid @RequestBody Items arrival) {
        TenantContext.requireTenantId();
        return tx.execute(status -> { post(id,lineId,arrival); return detail(id); });
    }

    private void post(long id,long lineId,Items items) {
        var lines = db.queryForList("SELECT * FROM purchase_order_line WHERE id=? AND order_id=? FOR UPDATE", lineId,id);
        if (lines.isEmpty()) throw new ApiException("Order line not found", HttpStatus.NOT_FOUND);
        var line = lines.get(0);
        String body = mapper.valueToTree(items).toString();
        var arrivals = db.queryForList("""
            INSERT INTO purchase_arrival(line_id,request_key,request_body,quantity) VALUES(?,?,?::jsonb,?)
            ON CONFLICT(request_key) DO NOTHING RETURNING id
            """, Long.class,lineId,items.key(),body,items.quantity());
        if (arrivals.isEmpty()) {
            Boolean same = db.queryForObject("SELECT line_id=? AND request_body=?::jsonb FROM purchase_arrival WHERE request_key=?",
                    Boolean.class,lineId,body,items.key());
            if (!Boolean.TRUE.equals(same)) throw conflict("Arrival request already used");
            return;
        }
        if (items.quantity() > (int)line.get("quantity") - (int)line.get("received"))
            throw conflict("Arrival exceeds the outstanding quantity");
        String mode = (String)line.get("tracking_mode");
        boolean tracked = !mode.equals("QUANTITY");
        if (items.identifiers().size() != (tracked ? items.quantity() : 0))
            throw invalid("Enter one identifier row per physical unit");
        for (int i=0;i<items.quantity();i++) {
            long unit = db.queryForObject("INSERT INTO stock_unit(arrival_id,variant_id) VALUES(?,?) RETURNING id",
                    Long.class, arrivals.get(0),line.get("variant_id"));
            if (tracked) identify(unit,mode,items.identifiers().get(i));
        }
        db.update("UPDATE purchase_order_line SET received=received+? WHERE id=?",items.quantity(),lineId);
    }

    private void identify(long unit,String mode,String row) {
        String[] ids = row.split(",",-1);
        String[] kinds = switch(mode) {
            case "SERIAL" -> new String[]{"SERIAL"};
            case "IMEI" -> ids.length==1 ? new String[]{"IMEI"} : new String[]{"IMEI","IMEI"};
            case "ENGINE_CHASSIS" -> new String[]{"ENGINE","CHASSIS"};
            default -> throw invalid("Unknown tracking mode");
        };
        if (ids.length!=kinds.length) throw invalid("Check the identifier format for this category");
        for (int i=0;i<ids.length;i++) {
            String value = ids[i].trim().toUpperCase(Locale.ROOT);
            if (value.isEmpty() || value.length()>100 || (kinds[i].equals("IMEI") && !value.matches("[0-9]{15}")))
                throw invalid("Enter a valid " + kinds[i]);
            if (db.update("INSERT INTO stock_identifier(unit_id,kind,value) VALUES(?,?,?) ON CONFLICT DO NOTHING",
                    unit,kinds[i],value)==0) throw conflict(kinds[i]+" already exists in stock");
        }
    }

    private static ApiException conflict(String message) {return new ApiException(message,HttpStatus.CONFLICT);}
    private static ApiException invalid(String message) {return new ApiException(message,HttpStatus.BAD_REQUEST);}
}
