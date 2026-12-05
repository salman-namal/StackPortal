package com.stackportal.controller.catalog;

import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/directory")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
public class DirectoryController {
    private final JdbcTemplate db;
    public DirectoryController(@Qualifier("dynamicTenantDataSource") DataSource ds){db=new JdbcTemplate(ds);}
    public record Store(@NotBlank @Size(max=160) String name,@NotNull @Size(max=100) String city,
        @NotNull @Size(max=40) String phone,@NotNull @Size(max=250) String address){}
    public record Category(@NotBlank @Size(max=100) String name,
        @NotNull @Pattern(regexp="QUANTITY|SERIAL|IMEI|ENGINE_CHASSIS") String tracking){}
    @GetMapping("/stores")
    public List<Map<String,Object>> stores(){
        TenantContext.requireTenantId();
        return db.queryForList("SELECT s.*, (SELECT count(*) FROM purchase_order p WHERE p.supplier_id=s.id) AS orders FROM supplier_store s ORDER BY lower(s.name)");
    }
    @GetMapping("/categories")
    public List<Map<String,Object>> categories(){
        TenantContext.requireTenantId();
        return db.queryForList("SELECT id,name,tracking_mode AS tracking FROM category ORDER BY lower(name)");
    }
    @PostMapping("/stores")
    public void addStore(@Valid @RequestBody Store s){
        TenantContext.requireTenantId();
        changed(db.update("INSERT INTO supplier_store(name,city,phone,address) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
            s.name().trim(),s.city().trim(),s.phone().trim(),s.address().trim()),"Store name already exists");
    }
    @PutMapping("/stores/{id}")
    public void editStore(@PathVariable long id,@Valid @RequestBody Store s){
        TenantContext.requireTenantId();
        try {
            changed(db.update("""
                UPDATE supplier_store SET name=?,city=?,phone=?,address=? WHERE id=? AND
                (name=? OR NOT EXISTS(SELECT 1 FROM purchase_order WHERE supplier_id=?))
                """,s.name().trim(),s.city().trim(),s.phone().trim(),s.address().trim(),id,s.name().trim(),id),
                "Store missing or its name is already used on an order");
        } catch(DataIntegrityViolationException e){throw conflict("Store name already exists");}
    }
    @PostMapping("/categories")
    public void addCategory(@Valid @RequestBody Category c){
        TenantContext.requireTenantId();
        changed(db.update("INSERT INTO category(name,tracking_mode) VALUES(?,?) ON CONFLICT DO NOTHING",c.name().trim(),c.tracking()),"Category already exists");
    }
    @PutMapping("/categories/{id}")
    public void editCategory(@PathVariable long id,@Valid @RequestBody Category c){
        TenantContext.requireTenantId();
        try {
            changed(db.update("""
                UPDATE category SET name=?,tracking_mode=? WHERE id=? AND
                (tracking_mode=? OR NOT EXISTS(SELECT 1 FROM product WHERE primary_category_id=?))
                """,c.name().trim(),c.tracking(),id,c.tracking(),id),"Category missing or tracking is already in use");
        } catch(DataIntegrityViolationException e){throw conflict("Category name already exists");}
    }
    @DeleteMapping("/{kind:stores|categories}/{id}")
    public void remove(@PathVariable String kind,@PathVariable long id){
        TenantContext.requireTenantId();
        try {
            changed(db.update(kind.equals("stores")?"DELETE FROM supplier_store WHERE id=?":"DELETE FROM category WHERE id=?",id),"Record already removed");
        } catch(DataIntegrityViolationException e){throw conflict("This record is in use");}
    }
    private static void changed(int n,String message){if(n==0)throw conflict(message);}
    private static ApiException conflict(String message){return new ApiException(message,HttpStatus.CONFLICT);}
}
