package com.stackportal.controller.catalog;

import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/directory") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
public class DirectoryController {
  private final JdbcTemplate db;
  private final TransactionTemplate tx;
  public DirectoryController(@Qualifier("dynamicTenantDataSource") DataSource ds) { db = new JdbcTemplate(ds); tx = new TransactionTemplate(new DataSourceTransactionManager(ds)); }
  public record Store(@NotBlank @Size(max=160) String name, @NotBlank @Size(max=40) String phone, @NotBlank @Size(max=100) String city, @NotBlank @Size(max=250) String address,
    @Size(max=120) String ownerName, @Size(max=40) String whatsapp, @Size(max=40) String alternatePhone, @Size(max=254) String email, @Size(max=120) String areaMarket, @Size(max=100) String province, @Size(max=500) String mapLink, @Size(max=40) String ntn, @Size(max=40) String strn, @Size(max=1000) String notes) {}
  public record StoreIds(@NotEmpty @Size(max=100) List<@Positive Long> ids) {}
  public record Category(@NotBlank @Size(max=100) String name, @NotNull @Pattern(regexp="QUANTITY|SERIAL|IMEI|ENGINE_CHASSIS") String tracking) {}
  private static String text(String value) { return value == null ? "" : value.trim(); }
  private void tenant() { TenantContext.requireTenantId(); }

  @GetMapping("/stores/options") public List<Map<String,Object>> storeOptions() { tenant(); return db.queryForList("SELECT id,name,code FROM supplier_store WHERE active ORDER BY lower(name)"); }
  @GetMapping("/stores") public Map<String,Object> stores(@RequestParam(defaultValue="") String search, @RequestParam(defaultValue="") String status, @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="10") int size) {
    tenant(); if(page<0||size<1||size>100) throw bad("Invalid page");
    String where=" WHERE (lower(s.name) LIKE ? OR lower(s.code) LIKE ? OR lower(s.city) LIKE ? OR lower(s.phone) LIKE ?)" + (status.isBlank()?"":" AND s.active=?");
    List<Object> args=new ArrayList<>(List.of("%"+text(search).toLowerCase()+"%","%"+text(search).toLowerCase()+"%","%"+text(search).toLowerCase()+"%","%"+text(search).toLowerCase()+"%"));
    if(!status.isBlank()) { if(!status.equals("ACTIVE")&&!status.equals("INACTIVE")) throw bad("Invalid status"); args.add(status.equals("ACTIVE")); }
    Long total=db.queryForObject("SELECT count(*) FROM supplier_store s"+where,Long.class,args.toArray()); args.add(size);args.add((long)page*size);
    return Map.of("total",total,"rows",db.queryForList("SELECT s.id,s.code,s.name,s.city,s.phone,s.active,CASE WHEN s.active THEN 'ACTIVE' ELSE 'INACTIVE' END AS status,s.created_at AS \"createdAt\",s.updated_at AS \"updatedAt\" FROM supplier_store s"+where+" ORDER BY lower(s.name) LIMIT ? OFFSET ?",args.toArray()));
  }
  @GetMapping("/stores/{id}") public Map<String,Object> store(@PathVariable long id) { tenant(); var rows=db.queryForList("SELECT s.id,s.code,s.name,s.phone,s.city,s.address,s.owner_name AS \"ownerName\",s.whatsapp,s.alternate_phone AS \"alternatePhone\",s.email,s.area_market AS \"areaMarket\",s.province,s.map_link AS \"mapLink\",s.ntn,s.strn,s.notes,s.active,CASE WHEN s.active THEN 'ACTIVE' ELSE 'INACTIVE' END AS status,s.created_at AS \"createdAt\",s.updated_at AS \"updatedAt\" FROM supplier_store s WHERE id=?",id); if(rows.isEmpty()) throw missing(); var result=rows.get(0); result.put("purchaseOrders",db.queryForList("SELECT id,supplier,ordered_at AS \"orderedAt\",(SELECT count(*) FROM stock_import i WHERE i.order_id=p.id) AS invoices,(SELECT coalesce(sum(quantity-received),0) FROM purchase_order_line l WHERE l.order_id=p.id) AS pending FROM purchase_order p WHERE supplier_id=? ORDER BY id DESC",id)); return result; }
  @PostMapping("/stores") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> addStore(@Valid @RequestBody Store s) { tenant(); uniquePhone(s.phone(),null); try { Long id=db.queryForObject("INSERT INTO supplier_store(name,phone,city,address,owner_name,whatsapp,alternate_phone,email,area_market,province,map_link,ntn,strn,notes) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,text(s.name()),text(s.phone()),text(s.city()),text(s.address()),text(s.ownerName()),text(s.whatsapp()),text(s.alternatePhone()),text(s.email()),text(s.areaMarket()),text(s.province()),text(s.mapLink()),text(s.ntn()),text(s.strn()),text(s.notes())); return store(id); } catch(DataIntegrityViolationException e) { throw duplicate(e); } }
  @PutMapping("/stores/{id}") public Map<String,Object> editStore(@PathVariable long id,@Valid @RequestBody Store s) { tenant(); uniquePhone(s.phone(),id); try { if(db.update("UPDATE supplier_store SET name=?,phone=?,city=?,address=?,owner_name=?,whatsapp=?,alternate_phone=?,email=?,area_market=?,province=?,map_link=?,ntn=?,strn=?,notes=? WHERE id=?",text(s.name()),text(s.phone()),text(s.city()),text(s.address()),text(s.ownerName()),text(s.whatsapp()),text(s.alternatePhone()),text(s.email()),text(s.areaMarket()),text(s.province()),text(s.mapLink()),text(s.ntn()),text(s.strn()),text(s.notes()),id)!=1) throw missing(); return store(id); } catch(DataIntegrityViolationException e){throw duplicate(e);} }
  @PatchMapping("/stores/{id}/status") public Map<String,Object> status(@PathVariable long id,@RequestParam boolean active) { tenant(); if(db.update("UPDATE supplier_store SET active=? WHERE id=?",active,id)!=1) throw missing(); return store(id); }
  @DeleteMapping("/stores/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void removeStore(@PathVariable long id) { tenant(); removeStores(List.of(id)); }
  @DeleteMapping("/stores") @ResponseStatus(HttpStatus.NO_CONTENT) public void removeStores(@Valid @RequestBody StoreIds request) { tenant(); removeStores(request.ids()); }
  @GetMapping("/categories") public List<Map<String,Object>> categories(){tenant();return db.queryForList("SELECT id,name,tracking_mode AS tracking FROM category ORDER BY lower(name)");}
  @PostMapping("/categories") public void addCategory(@Valid @RequestBody Category c){tenant();changed(db.update("INSERT INTO category(name,tracking_mode) VALUES(?,?) ON CONFLICT DO NOTHING",text(c.name()),c.tracking()),"Category already exists");}
  @PutMapping("/categories/{id}") public void editCategory(@PathVariable long id,@Valid @RequestBody Category c){tenant();try{changed(db.update("UPDATE category SET name=?,tracking_mode=? WHERE id=? AND (tracking_mode=? OR NOT EXISTS(SELECT 1 FROM product WHERE primary_category_id=?))",text(c.name()),c.tracking(),id,c.tracking(),id),"Category missing or tracking is already in use");}catch(DataIntegrityViolationException e){throw conflict("Category name already exists");}}
  @DeleteMapping("/categories/{id}") public void removeCategory(@PathVariable long id){tenant();try{changed(db.update("DELETE FROM category WHERE id=?",id),"Record already removed");}catch(DataIntegrityViolationException e){throw conflict("This record is in use");}}
  private void uniquePhone(String phone,Long excludedId) { String key=phoneKey(phone); Boolean exists=excludedId==null?db.queryForObject("SELECT EXISTS(SELECT 1 FROM supplier_store WHERE supplier_store_phone_key(phone)=?)",Boolean.class,key):db.queryForObject("SELECT EXISTS(SELECT 1 FROM supplier_store WHERE supplier_store_phone_key(phone)=? AND id<>?)",Boolean.class,key,excludedId); if(Boolean.TRUE.equals(exists)) throw conflict("Primary phone already belongs to another supplier store"); }
  private void removeStores(List<Long> requestedIds) { List<Long> ids=new ArrayList<>(new LinkedHashSet<>(requestedIds)); if(ids.size()!=requestedIds.size()) throw bad("A supplier store was selected more than once"); tx.executeWithoutResult(status -> { String marks=String.join(",",Collections.nCopies(ids.size(),"?")); Long linked=db.queryForObject("SELECT count(*) FROM purchase_order WHERE supplier_id IN ("+marks+")",Long.class,ids.toArray()); if(linked!=null&&linked>0) throw conflict("One or more selected stores are linked to purchase orders and cannot be deleted. Deactivate them instead."); if(db.update("DELETE FROM supplier_store WHERE id IN ("+marks+")",ids.toArray())!=ids.size()) throw conflict("One or more selected supplier stores no longer exist. Refresh and try again."); }); }
  private static String phoneKey(String value) { String digits=text(value).replaceAll("[^0-9]",""); if(digits.matches("^0[0-9]{10}$")) return "92"+digits.substring(1); return digits; }
  private static ApiException duplicate(DataIntegrityViolationException e) { String message=String.valueOf(e.getMostSpecificCause().getMessage()); return conflict(message.contains("supplier_store_phone_key_unique")?"Primary phone already belongs to another supplier store":"Store name already exists"); }
  private static void changed(int n,String message){if(n==0)throw conflict(message);} private static ApiException missing(){return new ApiException("Supplier store not found",HttpStatus.NOT_FOUND);} private static ApiException conflict(String m){return new ApiException(m,HttpStatus.CONFLICT);} private static ApiException bad(String m){return new ApiException(m,HttpStatus.BAD_REQUEST);}
}
