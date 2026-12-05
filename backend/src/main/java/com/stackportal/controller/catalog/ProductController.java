package com.stackportal.controller.catalog;

import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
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
@RequestMapping("/api/products")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','USER')")
public class ProductController {
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private static final String MANAGE = "hasAnyRole('ADMIN','MANAGER')";
    private static final String SUMMARY = """
        SELECT p.id, p.name, p.brand, p.model, p.version, c.name AS category,
               (SELECT count(*) FROM stock_unit u JOIN product_variant sv ON sv.id=u.variant_id
                WHERE sv.product_id=p.id AND u.status='AVAILABLE') AS available,
               p.primary_category_id AS "categoryId", v.cash_price AS "cashPrice", v.barcode, v.sku
        FROM product p JOIN category c ON c.id=p.primary_category_id
        JOIN product_variant v ON v.product_id=p.id AND v.attributes='{}'::jsonb
        """;

    public ProductController(@Qualifier("dynamicTenantDataSource") DataSource dataSource) {
        db = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    public record Option(Long id, @NotBlank @Size(max=100) String label,
                         @NotNull @DecimalMin("0") @Digits(integer=12, fraction=2) BigDecimal cashPrice) {}

    public record Form(@NotBlank @Size(max=160) String name, @NotBlank @Size(max=100) String brand,
                       @NotBlank @Size(max=100) String model, @NotNull Long categoryId,
                       @NotNull Set<@NotNull Long> extraCategories,
                       @NotNull @DecimalMin("0") @Digits(integer=12, fraction=2) BigDecimal cashPrice,
                       @Size(max=2800000) String photo, Long version, @NotNull @Size(max=100) List<@NotNull @Valid Option> variants) {}

    @GetMapping("/categories")
    public List<Map<String,Object>> categories() {
        TenantContext.requireTenantId();
        return db.queryForList("SELECT id,name FROM category ORDER BY name");
    }

    @GetMapping
    public Map<String,Object> list(@RequestParam(defaultValue="") String search,
                                   @RequestParam(defaultValue="0") int page,
                                   @RequestParam(defaultValue="10") int size) {
        TenantContext.requireTenantId();
        if (page < 0 || size < 1 || size > 100) throw invalid("Invalid page");
        String where = """
             WHERE p.active AND (concat_ws(' ',p.name,p.brand,p.model,c.name) ILIKE ?
                                 OR EXISTS (SELECT 1 FROM product_variant x WHERE x.product_id=p.id AND x.active AND (x.barcode=? OR x.sku=?)))
            """;
        String term = search.trim();
        Object[] args = {"%" + term + "%", term, term};
        Long total = db.queryForObject("SELECT count(*) FROM (" + SUMMARY + where + ") matches", Long.class, args);
        return Map.of("total", total, "rows", db.queryForList(SUMMARY + where + " ORDER BY p.id DESC LIMIT ? OFFSET ?",
                args[0], term, term, size, (long)page * size));
    }

    @GetMapping("/{id}")
    public Map<String,Object> get(@PathVariable long id) {
        TenantContext.requireTenantId();
        var rows = db.queryForList(SUMMARY + " WHERE p.active AND p.id=?", id);
        if (rows.isEmpty()) throw new ApiException("Product not found", HttpStatus.NOT_FOUND);
        var row = rows.get(0);
        row.put("photo", db.queryForObject("SELECT photo FROM product WHERE id=?", String.class, id));
        row.put("extraCategories", db.queryForList("SELECT category_id FROM product_extra_category WHERE product_id=?", Long.class, id));
        row.put("variants", db.queryForList("""
                SELECT id, attributes->>'option' AS label, cash_price AS "cashPrice", sku, barcode
                FROM product_variant WHERE product_id=? AND active AND attributes <> '{}'::jsonb ORDER BY id
                """, id));
        return row;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MANAGE)
    public Map<String,Object> create(@Valid @RequestBody Form f) {
        return save(null, f);
    }

    @PutMapping("/{id}")
    @PreAuthorize(MANAGE)
    public Map<String,Object> update(@PathVariable long id, @Valid @RequestBody Form f) {
        return save(id, f);
    }

    private Map<String,Object> save(Long existing, Form f) {
        TenantContext.requireTenantId();
        if (f.photo() != null && !f.photo().startsWith("data:image/png;base64,")
                && !f.photo().startsWith("data:image/jpeg;base64,") && !f.photo().startsWith("data:image/webp;base64,"))
            throw invalid("Choose a PNG, JPEG or WebP photo");
        return transaction.execute(status -> {
            var categories = new HashSet<>(f.extraCategories());
            if (!categories.add(f.categoryId())) throw invalid("Primary category already selected");
            for (long category : categories) {
                if (!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM category WHERE id=?)", Boolean.class, category)))
                    throw invalid("Unknown category");
            }
            Long id = existing;
            if (id == null) {
                id = db.queryForObject("INSERT INTO product(name,brand,model,primary_category_id,photo) VALUES(?,?,?,?,?) RETURNING id",
                        Long.class, f.name().trim(), f.brand().trim(), f.model().trim(), f.categoryId(), f.photo());
                db.update("INSERT INTO product_variant(product_id,sku,barcode,cash_price) VALUES(?,?,?,?)",
                        id, "SKU-" + id, "P" + id, f.cashPrice());
            } else {
                int changed = db.update("""
                    UPDATE product SET name=?,brand=?,model=?,primary_category_id=?,photo=?,version=version+1
                    WHERE id=? AND active AND version=?
                    """, f.name().trim(), f.brand().trim(), f.model().trim(), f.categoryId(), f.photo(), id, f.version());
                if (changed != 1) throw new ApiException("Product changed. Reload before editing.", HttpStatus.CONFLICT);
                db.update("UPDATE product_variant SET cash_price=? WHERE product_id=? AND attributes='{}'::jsonb", f.cashPrice(), id);
                db.update("DELETE FROM product_extra_category WHERE product_id=?", id);
            }
            for (long category : f.extraCategories())
                db.update("INSERT INTO product_extra_category(product_id,category_id) VALUES(?,?)", id, category);
            saveVariants(id, f.variants());
            return get(id);
        });
    }

    private void saveVariants(long productId, List<Option> variants) {
        var retained = new HashSet<Long>();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        // Keep archived identities available for historical order lines and barcode references.
        db.update("UPDATE product_variant SET active=false WHERE product_id=? AND attributes <> '{}'::jsonb", productId);
        for (Option option : variants) {
            String label = option.label().trim();
            if (!names.add(label)) throw invalid("Each variation must have a different name");
            if (option.id() == null) {
                String code = UUID.randomUUID().toString().replace("-", "");
                db.update("""
                    INSERT INTO product_variant(product_id,attributes,sku,barcode,cash_price)
                    VALUES(?,jsonb_build_object('option',cast(? as text)),?,?,?)
                    """, productId, label, "SKU-" + code, code, option.cashPrice());
            } else {
                if (!retained.add(option.id())) throw invalid("Duplicate variation");
                int updated = db.update("""
                    UPDATE product_variant SET attributes=jsonb_build_object('option',cast(? as text)), cash_price=?, active=true
                    WHERE id=? AND product_id=? AND attributes <> '{}'::jsonb
                    """, label, option.cashPrice(), option.id(), productId);
                if (updated != 1) throw invalid("Unknown variation");
            }
        }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MANAGE)
    public void archive(@PathVariable long id) {
        TenantContext.requireTenantId();
        if (db.update("UPDATE product SET active=false,version=version+1 WHERE id=? AND active", id) == 0)
            throw new ApiException("Product not found", HttpStatus.NOT_FOUND);
    }

    private static ApiException invalid(String message) {
        return new ApiException(message, HttpStatus.BAD_REQUEST);
    }
}
