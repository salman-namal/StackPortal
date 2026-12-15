package com.stackportal.controller.catalog;

import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/products") @PreAuthorize("hasAnyRole('ADMIN','MANAGER','USER')")
public class ProductController {
  private final JdbcTemplate db; private final TransactionTemplate tx; private static final String MANAGE="hasAnyRole('ADMIN','MANAGER')";
  private static final String SUMMARY="""
    SELECT p.id,p.name,p.short_name AS "shortName",p.brand,p.model,p.description,p.version,c.name AS category,p.primary_category_id AS "categoryId",
      v.id AS "variationId",v.sku,v.barcode,v.cash_price AS "retailPrice",v.sale_price AS "salePrice",u.name AS "unitName",u.short_code AS "unitCode",
      (SELECT count(*) FROM stock_unit su WHERE su.variant_id=v.id AND su.status='AVAILABLE') AS available
    FROM product p JOIN category c ON c.id=p.primary_category_id
    JOIN LATERAL (
      SELECT * FROM product_variant pv
      WHERE pv.product_id=p.id AND pv.active
      ORDER BY CASE WHEN pv.attributes='{}'::jsonb THEN 0 ELSE 1 END,pv.id
      LIMIT 1
    ) v ON TRUE
    JOIN unit u ON u.id=v.unit_id
    """;
  public ProductController(@Qualifier("dynamicTenantDataSource") DataSource source){db=new JdbcTemplate(source);tx=new TransactionTemplate(new DataSourceTransactionManager(source));}
  public record Variation(Long id,@NotNull @Positive Long unitId,@Size(max=60) String color,@Size(max=100) String sizeCapacity,
    @NotNull @DecimalMin("0") @Digits(integer=12,fraction=2) BigDecimal retailPrice,@DecimalMin("0") @Digits(integer=12,fraction=2) BigDecimal salePrice) {}
  public record Form(@NotBlank @Size(max=160) String name,@NotBlank @Size(max=100) String shortName,@NotBlank @Size(max=100) String brand,
    @NotBlank @Size(max=100) String model,@NotNull @Positive Long categoryId,@Size(max=1000) String description,
    @NotNull @Size(max=3) List<@Size(max=2800000) String> photos,@NotEmpty @Size(max=100) List<@Valid Variation> variations,Long version) {}
  @GetMapping("/categories") public List<Map<String,Object>> categories(){tenant();return db.queryForList("SELECT id,name FROM category ORDER BY lower(name)");}
  @GetMapping("/units") public List<Map<String,Object>> units(){tenant();return db.queryForList("SELECT id,name,short_code AS \"shortCode\" FROM unit ORDER BY is_default DESC,lower(name)");}
  @GetMapping public Map<String,Object> list(@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="10") int size,@RequestParam(required=false) Long categoryId,@RequestParam(defaultValue="id") String sortBy,@RequestParam(defaultValue="desc") String sortDir){tenant();if(page<0||size<1||size>100)throw bad("Invalid page");Map<String,String> sorts=Map.of("id","p.id","name","p.name","category","c.name","brand","p.brand","model","p.model","available","available","retailPrice","v.cash_price");String order=sorts.get(sortBy);if(order==null||!(sortDir.equalsIgnoreCase("asc")||sortDir.equalsIgnoreCase("desc")))throw bad("Invalid sort");String where=" WHERE p.active AND (concat_ws(' ',p.name,p.short_name,p.brand,p.model,c.name) ILIKE ? OR v.sku=? OR v.barcode=?)"+(categoryId==null?"":" AND p.primary_category_id=?");String term=search.trim();List<Object> args=new ArrayList<>(List.of("%"+term+"%",term,term));if(categoryId!=null)args.add(categoryId);Long total=db.queryForObject("SELECT count(*) FROM ("+SUMMARY+where+") matches",Long.class,args.toArray());args.add(size);args.add((long)page*size);return Map.of("total",total,"rows",db.queryForList(SUMMARY+where+" ORDER BY "+order+" "+sortDir+" LIMIT ? OFFSET ?",args.toArray()));}
  @GetMapping("/{id}") public Map<String,Object> get(@PathVariable long id){tenant();var rows=db.queryForList(SUMMARY+" WHERE p.active AND p.id=?",id);if(rows.isEmpty())throw new ApiException("Product not found",HttpStatus.NOT_FOUND);var result=rows.get(0);result.put("photos",db.queryForList("SELECT jsonb_array_elements_text(photos) FROM product WHERE id=?",String.class,id));result.put("variations",db.queryForList("SELECT v.id,v.sku,v.barcode,v.attributes->>'color' AS color,v.attributes->>'sizeCapacity' AS \"sizeCapacity\",v.unit_id AS \"unitId\",u.name AS \"unitName\",u.short_code AS \"unitCode\",v.cash_price AS \"retailPrice\",v.sale_price AS \"salePrice\",(SELECT count(*) FROM stock_unit su WHERE su.variant_id=v.id AND su.status='AVAILABLE') AS available,CASE WHEN EXISTS(SELECT 1 FROM stock_unit su WHERE su.variant_id=v.id AND su.status='AVAILABLE') THEN 'IN STOCK' ELSE 'OUT OF STOCK' END AS \"stockStatus\",v.attributes='{}'::jsonb AS \"defaultVariation\" FROM product_variant v JOIN unit u ON u.id=v.unit_id WHERE v.product_id=? AND v.active ORDER BY v.id",id));return result;}
  @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize(MANAGE) public Map<String,Object> create(@Valid @RequestBody Form f){return save(null,f);}
  @PutMapping("/{id}") @PreAuthorize(MANAGE) public Map<String,Object> update(@PathVariable long id,@Valid @RequestBody Form f){return save(id,f);}
  private Map<String,Object> save(Long existing,Form f){tenant();validPhotos(f.photos());return tx.execute(status->{ensureCategory(f.categoryId());ensureUnits(f.variations());Long id=existing;try{if(id==null){duplicateProduct(f,null);id=db.queryForObject("INSERT INTO product(name,short_name,brand,model,description,photos,primary_category_id) VALUES(?,?,?,?,?,?::jsonb,?) RETURNING id",Long.class,t(f.name()),t(f.shortName()),t(f.brand()),t(f.model()),t(f.description()),jsonPhotos(f.photos()),f.categoryId());}else{duplicateProduct(f,id);if(db.update("UPDATE product SET name=?,short_name=?,brand=?,model=?,description=?,photos=?::jsonb,primary_category_id=?,version=version+1 WHERE id=? AND active AND version=?",t(f.name()),t(f.shortName()),t(f.brand()),t(f.model()),t(f.description()),jsonPhotos(f.photos()),f.categoryId(),id,f.version())!=1)throw new ApiException("Product changed. Reload before editing.",HttpStatus.CONFLICT);db.update("UPDATE product_variant SET active=false WHERE product_id=?",id);}saveVariations(id,f.variations());return get(id);}catch(DataIntegrityViolationException e){throw new ApiException("A matching Product or Variation already exists. Open the existing record instead.",HttpStatus.CONFLICT);}});
  }
  private void saveVariations(long productId,List<Variation> variants){Set<String> seen=new HashSet<>();for(Variation v:variants){String key=(t(v.color()).toLowerCase()+"|"+t(v.sizeCapacity()).toLowerCase()+"|"+v.unitId());if(!seen.add(key))throw bad("Each variation must have a different Color, Size/Capacity, and Unit");String attributes=t(v.color()).isEmpty()&&t(v.sizeCapacity()).isEmpty()?"{}":jsonAttributes(v);if(v.id()!=null&&db.update("UPDATE product_variant SET attributes=?::jsonb,unit_id=?,cash_price=?,sale_price=?,active=true WHERE id=? AND product_id=?",attributes,v.unitId(),v.retailPrice(),v.salePrice(),v.id(),productId)==1)continue;Long variantId=db.queryForObject("INSERT INTO product_variant(product_id,attributes,unit_id,sku,barcode,cash_price,sale_price) VALUES(? ,?::jsonb,? ,?,?,?,?) RETURNING id",Long.class,productId,attributes,v.unitId(),"TMP-"+UUID.randomUUID(),"TMP-"+UUID.randomUUID(),v.retailPrice(),v.salePrice());db.update("UPDATE product_variant SET sku=?,barcode=? WHERE id=?","SKU-"+String.format("%06d",variantId),"SP"+String.format("%010d",variantId),variantId);}}
  @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize(MANAGE) public void archive(@PathVariable long id){tenant();if(db.update("UPDATE product SET active=false,version=version+1 WHERE id=? AND active",id)==0)throw new ApiException("Product not found",HttpStatus.NOT_FOUND);}
  private void duplicateProduct(Form f,Long except){boolean namedOnly=t(f.brand()).isEmpty()||t(f.model()).isEmpty();String sql="SELECT id FROM product WHERE active AND "+(namedOnly?"lower(btrim(name))=lower(btrim(?))":"lower(btrim(brand))=lower(btrim(?)) AND lower(btrim(model))=lower(btrim(?))")+(except==null?"":" AND id<>?");Object[] args;if(namedOnly)args=except==null?new Object[]{f.name()}:new Object[]{f.name(),except};else args=except==null?new Object[]{f.brand(),f.model()}:new Object[]{f.brand(),f.model(),except};if(!db.queryForList(sql,args).isEmpty())throw new ApiException("A matching Product already exists. Open the existing record instead.",HttpStatus.CONFLICT);}
  private void ensureCategory(long id){if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM category WHERE id=?)",Boolean.class,id)))throw bad("Unknown category");} private void ensureUnits(List<Variation> vs){for(Variation v:vs)if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM unit WHERE id=?)",Boolean.class,v.unitId())))throw bad("Unknown unit");}
  private static void validPhotos(List<String> photos){for(String p:photos)if(p!=null&&!p.isBlank()&&!p.startsWith("data:image/png;base64,")&&!p.startsWith("data:image/jpeg;base64,")&&!p.startsWith("data:image/webp;base64,"))throw bad("Choose PNG, JPEG or WebP photos");} private static String jsonPhotos(List<String> photos){return "["+photos.stream().filter(p->p!=null&&!p.isBlank()).map(p->'"'+p.replace("\\","\\\\").replace("\"","\\\"")+'"').reduce((a,b)->a+","+b).orElse("")+"]";} private static String jsonAttributes(Variation v){return "{\"color\":\""+t(v.color()).replace("\"","\\\"")+"\",\"sizeCapacity\":\""+t(v.sizeCapacity()).replace("\"","\\\"")+"\"}";} private static String t(String v){return v==null?"":v.trim();} private void tenant(){TenantContext.requireTenantId();} private static ApiException bad(String m){return new ApiException(m,HttpStatus.BAD_REQUEST);}
}
