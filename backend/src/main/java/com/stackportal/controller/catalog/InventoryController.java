package com.stackportal.controller.catalog;

import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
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
@RequestMapping("/api/inventory")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
public class InventoryController {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    public InventoryController(@Qualifier("dynamicTenantDataSource") DataSource source) {
        db=new JdbcTemplate(source);tx=new TransactionTemplate(new DataSourceTransactionManager(source));
    }
    public record Adjustment(@NotNull UUID key,@NotBlank String type,@Positive long variantId,
                             @Min(1) @Max(1000) int quantity,@NotBlank @Size(max=1000) String reason,
                             @NotNull @Size(max=1000) List<@NotNull @Positive Long> unitIds) {}
    public record Reversal(@NotBlank @Size(max=1000) String reason) {}
    private static ApiException invalid(String message){return new ApiException(message,HttpStatus.BAD_REQUEST);}
    private static ApiException conflict(String message){return new ApiException(message,HttpStatus.CONFLICT);}
    private static final String ADJUSTMENTS="""
      SELECT a.id,concat('ADJ-',lpad(a.id::text,6,'0')) AS "adjustmentNumber",a.adjustment_type AS type,
             a.quantity,a.reason,a.created_by AS "createdBy",a.created_at AS "createdAt",
             EXISTS (SELECT 1 FROM inventory_adjustment_reversal r WHERE r.adjustment_id=a.id) AS reversed,
             p.name AS product,v.sku,v.barcode
      FROM inventory_adjustment a JOIN product_variant v ON v.id=a.variant_id JOIN product p ON p.id=v.product_id
      """;

    @GetMapping("/dashboard")
    public Map<String,Object> dashboard(){
        TenantContext.requireTenantId();
        var counts=db.queryForMap("""
          SELECT (SELECT count(*) FROM product WHERE active) AS products,
                 (SELECT count(*) FROM product_variant v JOIN product p ON p.id=v.product_id WHERE v.active AND p.active) AS variations,
                 (SELECT count(*) FROM stock_unit WHERE status='AVAILABLE') AS available,
                 (SELECT count(*) FROM stock_unit WHERE status='PENDING') AS pending,
                 (SELECT count(*) FROM stock_unit WHERE status='DAMAGED') AS damaged,
                 (SELECT count(*) FROM stock_unit WHERE status='LOST') AS lost,
                 (SELECT count(*) FROM stock_unit WHERE status='SUPPLIER_RETURN') AS "supplierReturned",
                 (SELECT count(*) FROM product_variant v JOIN product p ON p.id=v.product_id WHERE v.active AND p.active AND NOT EXISTS (SELECT 1 FROM stock_unit u WHERE u.variant_id=v.id AND u.status='AVAILABLE')) AS "outOfStock"
          """);
        return Map.of("counts",counts,"recentAdjustments",db.queryForList(ADJUSTMENTS+" ORDER BY a.id DESC LIMIT 8"),
          "recentOrders",db.queryForList("SELECT id,po_number AS \"poNumber\",supplier,completed_at AS \"completedAt\" FROM purchase_order WHERE status='COMPLETED' ORDER BY completed_at DESC NULLS LAST,id DESC LIMIT 8"),
          "outOfStockItems",db.queryForList("SELECT v.id,p.name,v.sku,v.barcode FROM product_variant v JOIN product p ON p.id=v.product_id WHERE p.active AND v.active AND NOT EXISTS (SELECT 1 FROM stock_unit u WHERE u.variant_id=v.id AND u.status='AVAILABLE') ORDER BY p.name,v.id LIMIT 10"));
    }

    @GetMapping("/variants")
    public List<Map<String,Object>> variants(@RequestParam(defaultValue="") String search){
        TenantContext.requireTenantId();String term=search.trim();
        return db.queryForList("""
          SELECT v.id,p.name,v.sku,v.barcode,c.tracking_mode AS mode,
                 (SELECT count(*) FROM stock_unit u WHERE u.variant_id=v.id AND u.status='AVAILABLE') AS available
          FROM product_variant v JOIN product p ON p.id=v.product_id JOIN category c ON c.id=p.primary_category_id
          WHERE p.active AND v.active AND (p.name ILIKE ? OR v.sku ILIKE ? OR v.barcode ILIKE ?)
          ORDER BY p.name,v.id LIMIT 50
          ""","%"+term+"%","%"+term+"%","%"+term+"%");
    }
    @GetMapping("/variants/{id}/units")
    public List<Map<String,Object>> units(@PathVariable long id){
        TenantContext.requireTenantId();
        return db.queryForList("""
          SELECT u.id,coalesce((SELECT string_agg(i.kind||': '||i.value, ', ' ORDER BY i.kind,i.value) FROM stock_identifier i WHERE i.unit_id=u.id),'') AS identifiers
          FROM stock_unit u WHERE u.variant_id=? AND u.status='AVAILABLE' ORDER BY u.id LIMIT 1000
          """,id);
    }
    @GetMapping("/adjustments")
    public Map<String,Object> adjustments(@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="") String type,
                                          @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="10") int size){
        TenantContext.requireTenantId();if(page<0||size<1||size>100)throw invalid("Invalid page");
        if(!type.isBlank()&&!Set.of("DAMAGED","LOST","SUPPLIER_RETURN").contains(type))throw invalid("Invalid adjustment type");
        String where=" WHERE (p.name ILIKE ? OR v.sku ILIKE ? OR v.barcode ILIKE ? OR concat('ADJ-',lpad(a.id::text,6,'0')) ILIKE ?)"+(type.isBlank()?"":" AND a.adjustment_type=?");
        String term="%"+search.trim()+"%";var args=new ArrayList<Object>(List.of(term,term,term,term));if(!type.isBlank())args.add(type);
        Long total=db.queryForObject("SELECT count(*) FROM ("+ADJUSTMENTS+where+") x",Long.class,args.toArray());
        args.add(size);args.add((long)page*size);return Map.of("total",total,"rows",db.queryForList(ADJUSTMENTS+where+" ORDER BY a.id DESC LIMIT ? OFFSET ?",args.toArray()));
    }
    @GetMapping("/adjustments/{id}")
    public Map<String,Object> adjustment(@PathVariable long id){
        TenantContext.requireTenantId();var rows=db.queryForList(ADJUSTMENTS+" WHERE a.id=?",id);if(rows.isEmpty())throw new ApiException("Adjustment not found",HttpStatus.NOT_FOUND);
        var result=new LinkedHashMap<String,Object>(rows.get(0));result.put("units",db.queryForList("""
          SELECT u.id,coalesce((SELECT string_agg(i.kind||': '||i.value, ', ' ORDER BY i.kind,i.value) FROM stock_identifier i WHERE i.unit_id=u.id),'') AS identifiers
          FROM inventory_adjustment_unit au JOIN stock_unit u ON u.id=au.stock_unit_id WHERE au.adjustment_id=? ORDER BY u.id
          """,id));result.put("reversal",db.queryForList("SELECT reason,created_by AS \"createdBy\",created_at AS \"createdAt\" FROM inventory_adjustment_reversal WHERE adjustment_id=?",id));return result;
    }
    @PostMapping("/adjustments/{id}/reverse")
    public Map<String,Object> reverse(@PathVariable long id,@Valid @RequestBody Reversal input,Principal principal){
        TenantContext.requireTenantId();return tx.execute(s->{
            var rows=db.queryForList("SELECT adjustment_type,quantity FROM inventory_adjustment WHERE id=? FOR UPDATE",id);
            if(rows.isEmpty())throw new ApiException("Adjustment not found",HttpStatus.NOT_FOUND);
            if(!db.queryForList("SELECT id FROM inventory_adjustment_reversal WHERE adjustment_id=?",Long.class,id).isEmpty())throw conflict("This adjustment has already been reversed");
            String type=(String)rows.get(0).get("adjustment_type");int qty=((Number)rows.get(0).get("quantity")).intValue();
            var units=db.queryForList("SELECT stock_unit_id FROM inventory_adjustment_unit WHERE adjustment_id=? ORDER BY stock_unit_id",Long.class,id);
            if(units.size()!=qty)throw conflict("Adjustment units do not match its quantity");
            for(long unit:units)if(db.update("UPDATE stock_unit SET status='AVAILABLE' WHERE id=? AND status=?",unit,type)!=1)throw conflict("An adjusted unit has changed; reversal was not applied");
            db.update("INSERT INTO inventory_adjustment_reversal(adjustment_id,reason,created_by) VALUES(?,?,?)",id,input.reason().trim(),principal==null?"unknown":principal.getName());
            return adjustment(id);
        });
    }
    @PostMapping("/adjustments")
    public Map<String,Object> create(@Valid @RequestBody Adjustment input,Principal principal){
        TenantContext.requireTenantId();if(!Set.of("DAMAGED","LOST","SUPPLIER_RETURN").contains(input.type()))throw invalid("Invalid adjustment type");
        return tx.execute(s->{
            var variants=db.queryForList("SELECT c.tracking_mode AS mode FROM product_variant v JOIN product p ON p.id=v.product_id JOIN category c ON c.id=p.primary_category_id WHERE v.id=? AND v.active AND p.active FOR UPDATE OF v",input.variantId());
            if(variants.isEmpty())throw new ApiException("Product variation not found",HttpStatus.NOT_FOUND);
            if(!db.queryForList("SELECT id FROM inventory_adjustment WHERE request_key=?",Long.class,input.key()).isEmpty())throw conflict("This adjustment was already submitted");
            boolean tracked=!"QUANTITY".equals(variants.get(0).get("mode"));List<Long> ids;
            if(tracked){if(input.unitIds().size()!=input.quantity()||new HashSet<>(input.unitIds()).size()!=input.quantity())throw invalid("Select one distinct unit per item");ids=input.unitIds().stream().sorted().toList();}
            else {if(!input.unitIds().isEmpty())throw invalid("Unit selection is not required for quantity-tracked products");ids=db.queryForList("SELECT id FROM stock_unit WHERE variant_id=? AND status='AVAILABLE' ORDER BY id LIMIT ? FOR UPDATE",Long.class,input.variantId(),input.quantity());}
            if(ids.size()!=input.quantity())throw conflict("Not enough available stock");
            Long adjustmentId=db.queryForObject("INSERT INTO inventory_adjustment(request_key,adjustment_type,variant_id,quantity,reason,created_by) VALUES(?,?,?,?,?,?) RETURNING id",Long.class,input.key(),input.type(),input.variantId(),input.quantity(),input.reason().trim(),principal==null?"unknown":principal.getName());
            for(long unit:ids){if(db.update("UPDATE stock_unit SET status=? WHERE id=? AND variant_id=? AND status='AVAILABLE'",input.type(),unit,input.variantId())!=1)throw conflict("A selected item is no longer available; reload and try again");db.update("INSERT INTO inventory_adjustment_unit(adjustment_id,stock_unit_id) VALUES(?,?)",adjustmentId,unit);}
            return adjustment(adjustmentId);
        });
    }
}
