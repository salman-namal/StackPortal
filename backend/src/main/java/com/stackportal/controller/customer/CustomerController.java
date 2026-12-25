package com.stackportal.controller.customer;

import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/customers")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','USER')")
public class CustomerController {
  private final JdbcTemplate db;
  public CustomerController(@Qualifier("dynamicTenantDataSource") DataSource source) { db = new JdbcTemplate(source); }
  public record Customer(@NotBlank @Pattern(regexp="INDIVIDUAL|COMPANY") String type,
      @NotBlank @Size(max=160) String name, @Size(max=160) String contactPerson,
      @NotBlank @Size(max=30) String mobile, @Size(max=500) String address,
      @Size(max=1000) String notes) {}
  public record Status(@NotNull Boolean active) {}
  private static final String FIELDS = "id,type,name,contact_person AS \"contactPerson\",mobile,address,notes,active,created_by AS \"createdBy\",created_at AS \"createdAt\",updated_at AS \"updatedAt\"";
  private static String clean(String s) { return s == null ? "" : s.trim(); }
  private static ApiException bad(String message) { return new ApiException(message,HttpStatus.BAD_REQUEST); }
  private static ApiException missing() { return new ApiException("Customer not found",HttpStatus.NOT_FOUND); }
  private static String phone(String value) {
    String s=clean(value);
    if (!s.matches("[+0-9 ()-]+") || s.indexOf('+')>0 || s.chars().filter(c->c=='+').count()>1) throw bad("Enter a valid mobile number");
    String digits=s.replaceAll("[^0-9]","");
    if (digits.matches("0[0-9]{10}")) digits="92"+digits.substring(1);
    else if (digits.startsWith("00")) digits=digits.substring(2);
    if (!digits.matches("[0-9]{7,15}")) throw bad("Mobile number must contain 7 to 15 digits");
    return digits;
  }
  @GetMapping public Map<String,Object> list(@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="") String type,@RequestParam(defaultValue="") String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="10") int size) {
    TenantContext.requireTenantId();
    if(page<0||size<1||size>100||search.length()>160) throw bad("Invalid search or page");
    if(!type.isBlank()&&!Set.of("INDIVIDUAL","COMPANY").contains(type)) throw bad("Invalid customer type");
    if(!status.isBlank()&&!Set.of("ACTIVE","INACTIVE").contains(status)) throw bad("Invalid status");
    String where=" WHERE (name ILIKE ? OR mobile ILIKE ? OR contact_person ILIKE ?)"+(type.isBlank()?"":" AND type=?")+(status.isBlank()?"":" AND active=?");
    String term="%"+search.trim()+"%"; List<Object> args=new ArrayList<>(List.of(term,term,term));
    if(!type.isBlank())args.add(type); if(!status.isBlank())args.add(status.equals("ACTIVE"));
    Long total=db.queryForObject("SELECT count(*) FROM customer"+where,Long.class,args.toArray());
    args.add(size);args.add((long)page*size);
    return Map.of("total",total,"rows",db.queryForList("SELECT "+FIELDS+" FROM customer"+where+" ORDER BY lower(name),id LIMIT ? OFFSET ?",args.toArray()));
  }
  @GetMapping("/{id}") public Map<String,Object> get(@PathVariable long id) {
    TenantContext.requireTenantId(); var rows=db.queryForList("SELECT "+FIELDS+" FROM customer WHERE id=?",id); if(rows.isEmpty()) throw missing(); return rows.get(0);
  }
  @PostMapping @PreAuthorize("hasAnyRole('ADMIN','MANAGER')") @ResponseStatus(HttpStatus.CREATED)
  public Map<String,Object> create(@Valid @RequestBody Customer c,Principal principal) {
    TenantContext.requireTenantId(); try {
      Long id=db.queryForObject("INSERT INTO customer(type,name,contact_person,mobile,address,notes,created_by) VALUES(?,?,?,?,?,?,?) RETURNING id",Long.class,c.type(),clean(c.name()),c.type().equals("COMPANY")?clean(c.contactPerson()):"",phone(c.mobile()),clean(c.address()),clean(c.notes()),principal.getName()); return get(id);
    } catch(DuplicateKeyException e) { throw new ApiException("Mobile number already belongs to another customer",HttpStatus.CONFLICT); }
  }
  @PutMapping("/{id}") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
  public Map<String,Object> update(@PathVariable long id,@Valid @RequestBody Customer c) {
    TenantContext.requireTenantId(); try {
      if(db.update("UPDATE customer SET type=?,name=?,contact_person=?,mobile=?,address=?,notes=?,updated_at=now() WHERE id=?",c.type(),clean(c.name()),c.type().equals("COMPANY")?clean(c.contactPerson()):"",phone(c.mobile()),clean(c.address()),clean(c.notes()),id)!=1) throw missing(); return get(id);
    } catch(DuplicateKeyException e) { throw new ApiException("Mobile number already belongs to another customer",HttpStatus.CONFLICT); }
  }
  @PatchMapping("/{id}/status") @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
  public Map<String,Object> status(@PathVariable long id,@Valid @RequestBody Status status) {
    TenantContext.requireTenantId(); if(db.update("UPDATE customer SET active=?,updated_at=now() WHERE id=?",status.active(),id)!=1) throw missing(); return get(id);
  }
}
