package com.stackportal.controller.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stackportal.common.exception.ApiException;
import com.stackportal.tenant.context.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import java.util.*;

@RestController
@RequestMapping("/api/purchase-orders")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
public class PurchaseOrderController {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private static final String SUMMARY = """
        SELECT o.id,o.po_number AS "poNumber",o.supplier,o.ordered_at AS "orderedAt",o.expected_delivery_date AS "expectedDeliveryDate",o.notes,o.status,
               o.subtotal,o.discount_total AS "discountTotal",o.tax_total AS "taxTotal",o.grand_total AS total,
               sum(l.quantity) AS ordered, sum(l.received) AS received,
               o.order_discount_type AS "orderDiscountType",o.order_discount_value AS "orderDiscountValue",
               o.default_tax_name AS "defaultTaxName",o.default_tax_rate AS "defaultTaxRate"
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
    public record BulkArrivalLine(@Positive long lineId, @Valid @NotNull Items arrival) {}
    public record BulkArrival(@NotEmpty @Size(max=100) List<@Valid @NotNull BulkArrivalLine> lines) {}
    public record BulkDownload(@NotEmpty @Size(max=50) List<@NotNull @Positive Long> ids) {}
    public record Line(@NotBlank String barcode, @Min(1) @Max(1000) int quantity,
                       @NotNull @DecimalMin("0") @Digits(integer=12,fraction=2) BigDecimal cost,
                       String discountType, @DecimalMin("0") BigDecimal discountValue,
                       @Size(max=40) String taxName, @DecimalMin("0") @DecimalMax("100") BigDecimal taxRate,
                       @Valid Items arrival) {
        public Line(String barcode,int quantity,BigDecimal cost,Items arrival) { this(barcode,quantity,cost,null,BigDecimal.ZERO,null,null,arrival); }
    }
    public record Order(@NotNull UUID key, @NotBlank @Size(max=160) String supplier,
                        LocalDate orderDate, LocalDate expectedDeliveryDate, @Size(max=2000) String notes,
                        String status, String orderDiscountType, @DecimalMin("0") BigDecimal orderDiscountValue,
                        @Size(max=40) String defaultTaxName, @DecimalMin("0") @DecimalMax("100") BigDecimal defaultTaxRate,
                        @NotEmpty @Size(max=100) List<@Valid @NotNull Line> lines) {
        public Order(UUID key,String supplier,List<Line> lines) { this(key,supplier,null,null,"","ORDERED",null,BigDecimal.ZERO,"No tax",BigDecimal.ZERO,lines); }
    }

    @GetMapping("/variant")
    public Map<String,Object> variant(@RequestParam String barcode) {
        TenantContext.requireTenantId();
        var rows = db.queryForList(VARIANT, barcode.trim());
        if (rows.isEmpty()) throw new ApiException("Unknown or archived barcode", HttpStatus.NOT_FOUND);
        return rows.get(0);
    }

    @GetMapping
    public Map<String,Object> list(@RequestParam(defaultValue="") String search,@RequestParam(required=false) String status,
                                   @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        TenantContext.requireTenantId();
        if(page<0||size<1||size>100) throw invalid("Invalid page size");
        String where=" WHERE (lower(o.supplier) LIKE ? OR lower(o.po_number) LIKE ?)"+(status==null||status.isBlank()?"":" AND o.status=?");
        List<Object> args=new ArrayList<>(List.of("%"+search.trim().toLowerCase()+"%","%"+search.trim().toLowerCase()+"%")); if(status!=null&&!status.isBlank())args.add(status);
        Long total=db.queryForObject("SELECT count(*) FROM purchase_order o"+where,Long.class,args.toArray()); args.add(size);args.add((long)page*size);
        return Map.of("total",total,"rows",db.queryForList("SELECT o.id,o.po_number AS \"poNumber\",o.supplier,o.ordered_at AS \"orderedAt\",o.expected_delivery_date AS \"expectedDeliveryDate\",o.status,o.grand_total AS total,coalesce((SELECT sum(quantity) FROM purchase_order_line l WHERE l.order_id=o.id),0) AS ordered,coalesce((SELECT sum(received) FROM purchase_order_line l WHERE l.order_id=o.id),0) AS received FROM purchase_order o"+where+" ORDER BY o.id DESC LIMIT ? OFFSET ?",args.toArray()));
    }

    @GetMapping("/products/search")
    public Map<String,Object> searchProducts(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        TenantContext.requireTenantId(); if(page<0||size<1||size>100) throw invalid("Invalid page size");
        String term="%"+q.trim()+"%"; Long total=db.queryForObject("SELECT count(*) FROM product_variant v JOIN product p ON p.id=v.product_id WHERE v.active AND p.active AND (p.name ILIKE ? OR v.sku ILIKE ? OR v.barcode ILIKE ?)",Long.class,term,term,term);
        return Map.of("total",total,"rows",db.queryForList("SELECT v.id,v.barcode,v.sku,concat_ws(' · ',p.name,nullif(v.attributes->>'option','')) AS description,u.name AS \"unitName\",u.short_code AS \"unitCode\",v.cash_price AS \"purchaseCost\",c.tracking_mode AS mode FROM product_variant v JOIN product p ON p.id=v.product_id JOIN category c ON c.id=p.primary_category_id JOIN unit u ON u.id=v.unit_id WHERE v.active AND p.active AND (p.name ILIKE ? OR v.sku ILIKE ? OR v.barcode ILIKE ?) ORDER BY p.name,v.sku LIMIT ? OFFSET ?",term,term,term,size,(long)page*size));
    }

    @GetMapping("/{id}")
    public Map<String,Object> detail(@PathVariable long id) {
        TenantContext.requireTenantId();
        var rows = db.queryForList(SUMMARY + " WHERE o.id=? GROUP BY o.id", id);
        if (rows.isEmpty()) throw new ApiException("Purchase order not found", HttpStatus.NOT_FOUND);
        var result = rows.get(0);
        result.put("lines", db.queryForList("""
            SELECT l.id,l.description,l.tracking_mode AS mode,v.barcode,v.sku,u.name AS "unitName",u.short_code AS "unitCode",l.quantity,l.received,l.unit_cost AS cost,
              l.discount_type AS "discountType",l.discount_value AS "discountValue",l.tax_name AS "taxName",l.tax_rate AS "taxRate",
              l.line_subtotal AS "lineSubtotal",l.line_discount AS "lineDiscount",l.line_tax AS "lineTax",l.line_total AS "lineTotal"
            FROM purchase_order_line l JOIN product_variant v ON v.id=l.variant_id JOIN unit u ON u.id=v.unit_id
            WHERE l.order_id=? ORDER BY l.id
            """, id));
        result.put("invoices",db.queryForList("SELECT invoice,purchase_date AS date FROM stock_import WHERE order_id=? ORDER BY id",id));
        return result;
    }

    @PostMapping
    public Map<String,Object> create(@Valid @RequestBody Order order) {
        TenantContext.requireTenantId();
        LocalDate today=LocalDate.now(java.time.ZoneId.systemDefault());
        if (order.orderDate()!=null && order.orderDate().isAfter(today)) throw invalid("Order date cannot be later than today");
        if (order.expectedDeliveryDate()!=null && order.orderDate()!=null && order.expectedDeliveryDate().isBefore(order.orderDate())) throw invalid("Expected delivery date cannot be earlier than the order date");
        return tx.execute(status -> {
            var matchingStores = db.queryForList("SELECT active FROM supplier_store WHERE lower(name)=lower(?)", Boolean.class, order.supplier().trim());
            if (!matchingStores.isEmpty() && !Boolean.TRUE.equals(matchingStores.get(0)))
                throw conflict("This supplier store is inactive and cannot be selected for a new purchase order");
            String body = mapper.valueToTree(order).toString();
            var ids = db.queryForList("""
            INSERT INTO purchase_order(supplier,ordered_at,expected_delivery_date,notes,status,order_discount_type,order_discount_value,default_tax_name,default_tax_rate,po_number,request_key,request_body) VALUES(?,coalesce(?::date,now()),?,?,?,?,?,?,?,concat('PO-',lpad(nextval('purchase_order_id_seq')::text,6,'0')),?,?::jsonb)
                ON CONFLICT(request_key) DO NOTHING RETURNING id
                """, Long.class, order.supplier().trim(),order.orderDate(),order.expectedDeliveryDate(),text(order.notes()),normalStatus(order.status()),order.orderDiscountType(),zero(order.orderDiscountValue()),taxName(order.defaultTaxName()),zero(order.defaultTaxRate()), order.key(), body);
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
                    INSERT INTO purchase_order_line(order_id,variant_id,description,tracking_mode,quantity,unit_cost,discount_type,discount_value,tax_name,tax_rate)
                    VALUES(?,?,?,?,?,?,?,?,?,?) RETURNING id
                    """, Long.class, id,variantId,variant.get("description"),variant.get("mode"),line.quantity(),line.cost(),
                    line.discountType(),zero(line.discountValue()),line.taxName(),line.taxRate());
                if (line.arrival()!=null) post(id,lineId,line.arrival());
            }
            recalculate(id);
            return detail(id);
        });
    }

    @PostMapping("/{id}/lines/{lineId}/arrivals")
    public Map<String,Object> receive(@PathVariable long id,@PathVariable long lineId,@Valid @RequestBody Items arrival) {
        TenantContext.requireTenantId();
        return tx.execute(status -> { post(id,lineId,arrival); return detail(id); });
    }

    @PostMapping("/{id}/arrivals/all")
    public Map<String,Object> receiveAll(@PathVariable long id,@Valid @RequestBody BulkArrival request) {
        TenantContext.requireTenantId();
        return tx.execute(s->{
            String state=db.queryForObject("SELECT status FROM purchase_order WHERE id=? FOR UPDATE",String.class,id);
            if(!"ORDERED".equals(state)&&!"PARTIALLY_RECEIVED".equals(state))throw conflict("Only ordered or partially received orders can receive items");
            var remaining=db.queryForList("SELECT id,quantity-received AS remaining FROM purchase_order_line WHERE order_id=? AND received<quantity FOR UPDATE",id);
            var expected=new HashMap<Long,Integer>();for(var line:remaining)expected.put(((Number)line.get("id")).longValue(),((Number)line.get("remaining")).intValue());
            var seen=new HashSet<Long>();for(var line:request.lines()){if(!seen.add(line.lineId())||!Objects.equals(expected.get(line.lineId()),line.arrival().quantity()))throw invalid("All remaining quantities must be included exactly once");}
            if(expected.isEmpty()||seen.size()!=expected.size())throw invalid("All remaining items must be included");
            for(var line:request.lines())post(id,line.lineId(),line.arrival());
            return detail(id);
        });
    }

    @PostMapping(value="/pdf/bulk",produces="application/zip")
    public ResponseEntity<byte[]> downloadMany(@Valid @RequestBody BulkDownload request) throws Exception {
        TenantContext.requireTenantId();var ids=new LinkedHashSet<>(request.ids());if(ids.size()!=request.ids().size())throw invalid("Duplicate orders are not allowed");
        try(var bytes=new ByteArrayOutputStream();var zip=new ZipOutputStream(bytes)){
            for(long id:ids){var order=detail(id);String filename=String.valueOf(order.get("poNumber")).replaceAll("[^A-Za-z0-9_-]","_")+"-"+id+".pdf";zip.putNextEntry(new ZipEntry(filename));zip.write(renderPdf(order));zip.closeEntry();}
            zip.finish();return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"purchase-orders.zip\"").contentType(MediaType.parseMediaType("application/zip")).body(bytes.toByteArray());
        }
    }

    @PostMapping("/{id}/place")
    public Map<String,Object> place(@PathVariable long id) { TenantContext.requireTenantId(); return tx.execute(s->{String state=db.queryForObject("SELECT status FROM purchase_order WHERE id=? FOR UPDATE",String.class,id);if(!"DRAFT".equals(state))throw conflict("Only draft purchase orders can be placed");db.update("UPDATE purchase_order SET status='ORDERED' WHERE id=?",id);return detail(id);}); }

    @PostMapping("/{id}/cancel")
    public Map<String,Object> cancel(@PathVariable long id,@RequestBody(required=false) Map<String,String> request) { TenantContext.requireTenantId();return tx.execute(s->{String state=db.queryForObject("SELECT status FROM purchase_order WHERE id=? FOR UPDATE",String.class,id);Integer received=db.queryForObject("SELECT coalesce(sum(received),0) FROM purchase_order_line WHERE order_id=?",Integer.class,id);if(!"ORDERED".equals(state)||(received!=null&&received>0))throw conflict("Only unreceived ordered purchase orders can be cancelled");db.update("UPDATE purchase_order SET status='CANCELLED',cancelled_at=now(),cancellation_reason=? WHERE id=?",text(request==null?null:request.get("reason")),id);return detail(id);}); }

    @PostMapping("/{id}/complete")
    public Map<String,Object> complete(@PathVariable long id) { TenantContext.requireTenantId();return tx.execute(s->{String state=db.queryForObject("SELECT status FROM purchase_order WHERE id=? FOR UPDATE",String.class,id);if(!"RECEIVED".equals(state)&&!"PARTIALLY_RECEIVED".equals(state))throw conflict("Only received or partially received purchase orders can be completed");var lines=db.queryForList("SELECT id,variant_id,received FROM purchase_order_line WHERE order_id=? FOR UPDATE",id);boolean hasReceived=false;for(var line:lines){long lineId=((Number)line.get("id")).longValue();int qty=((Number)line.get("received")).intValue();if(qty==0)continue;hasReceived=true;int inserted=db.update("INSERT INTO stock_movement(purchase_order_id,purchase_order_line_id,variant_id,quantity,movement_type) VALUES(?,?,?,?, 'PURCHASE_ORDER_COMPLETION') ON CONFLICT(purchase_order_line_id,movement_type) DO NOTHING",id,lineId,((Number)line.get("variant_id")).longValue(),qty);if(inserted!=1)throw conflict("Inventory was already posted for this order line");int activated=db.update("UPDATE stock_unit SET status='AVAILABLE' WHERE arrival_id IN (SELECT id FROM purchase_arrival WHERE line_id=?) AND status='PENDING'",lineId);if(activated!=qty)throw conflict("Received stock does not match pending stock units; order was not completed");}if(!hasReceived)throw conflict("Receive at least one item before completing the order");db.update("UPDATE purchase_order SET status='COMPLETED',completed_at=now() WHERE id=?",id);return detail(id);}); }

    private void post(long id,long lineId,Items items) {
        String orderStatus=db.queryForObject("SELECT status FROM purchase_order WHERE id=? FOR UPDATE",String.class,id);
        if (!"ORDERED".equals(orderStatus) && !"PARTIALLY_RECEIVED".equals(orderStatus)) throw conflict("Only an ordered purchase order can receive stock");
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
            long unit = db.queryForObject("INSERT INTO stock_unit(arrival_id,variant_id,status) VALUES(?,?,'PENDING') RETURNING id",
                    Long.class, arrivals.get(0),line.get("variant_id"));
            if (tracked) identify(unit,mode,items.identifiers().get(i));
        }
        db.update("UPDATE purchase_order_line SET received=received+? WHERE id=?",items.quantity(),lineId);
        updateReceivingStatus(id);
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
    private void recalculate(long orderId) {
        var order=db.queryForMap("SELECT order_discount_type,order_discount_value,default_tax_name,default_tax_rate FROM purchase_order WHERE id=?",orderId);
        var lines=db.queryForList("SELECT id,quantity,unit_cost,discount_type,discount_value,tax_name,tax_rate FROM purchase_order_line WHERE order_id=?",orderId);
        BigDecimal subtotal=BigDecimal.ZERO, lineDiscounts=BigDecimal.ZERO; var bases=new ArrayList<BigDecimal>();
        for(var l:lines){BigDecimal gross=money(((BigDecimal)l.get("unit_cost")).multiply(BigDecimal.valueOf((Integer)l.get("quantity"))));BigDecimal disc=discount(gross,(String)l.get("discount_type"),(BigDecimal)l.get("discount_value")); bases.add(gross.subtract(disc));subtotal=subtotal.add(gross);lineDiscounts=lineDiscounts.add(disc);db.update("UPDATE purchase_order_line SET line_subtotal=?,line_discount=? WHERE id=?",gross,disc,l.get("id"));}
        BigDecimal base=bases.stream().reduce(BigDecimal.ZERO,BigDecimal::add), overall=discount(base,(String)order.get("order_discount_type"),(BigDecimal)order.get("order_discount_value")); BigDecimal taxTotal=BigDecimal.ZERO;
        for(int i=0;i<lines.size();i++){var l=lines.get(i);BigDecimal share=base.signum()==0?BigDecimal.ZERO:money(overall.multiply(bases.get(i)).divide(base,8,RoundingMode.HALF_UP)); BigDecimal taxable=bases.get(i).subtract(share); BigDecimal rate=(BigDecimal)l.get("tax_rate"); if(rate==null)rate=(BigDecimal)order.get("default_tax_rate"); BigDecimal tax=money(taxable.multiply(rate).divide(BigDecimal.valueOf(100))); taxTotal=taxTotal.add(tax);db.update("UPDATE purchase_order_line SET line_tax=?,line_total=? WHERE id=?",tax,money(taxable.add(tax)),l.get("id"));}
        db.update("UPDATE purchase_order SET subtotal=?,discount_total=?,tax_total=?,grand_total=? WHERE id=?",money(subtotal),money(lineDiscounts.add(overall)),money(taxTotal),money(base.subtract(overall).add(taxTotal)),orderId);
    }

    @PutMapping("/{id}")
    public Map<String,Object> update(@PathVariable long id,@Valid @RequestBody Order order) {
        TenantContext.requireTenantId();
        LocalDate today=LocalDate.now(java.time.ZoneId.systemDefault());
        if(order.orderDate()!=null&&order.orderDate().isAfter(today)) throw invalid("Order date cannot be later than today");
        if(order.expectedDeliveryDate()!=null&&order.orderDate()!=null&&order.expectedDeliveryDate().isBefore(order.orderDate())) throw invalid("Expected delivery date cannot be earlier than the order date");
        return tx.execute(s->{
            var existing=db.queryForList("SELECT status FROM purchase_order WHERE id=? FOR UPDATE",id);
            if(existing.isEmpty()) throw new ApiException("Purchase order not found",HttpStatus.NOT_FOUND);
            String current=String.valueOf(existing.get(0).get("status"));
            Integer received=db.queryForObject("SELECT coalesce(sum(received),0) FROM purchase_order_line WHERE order_id=?",Integer.class,id);
            if(!"DRAFT".equals(current) && (received==null||received>0)) throw conflict("Orders with recorded receipts cannot be edited");
            if(!"DRAFT".equals(current)) throw conflict("Only draft purchase orders can be edited");
            db.update("UPDATE purchase_order SET supplier=?,ordered_at=coalesce(?::date,ordered_at),expected_delivery_date=?,notes=?,order_discount_type=?,order_discount_value=?,default_tax_name=?,default_tax_rate=? WHERE id=?",order.supplier().trim(),order.orderDate(),order.expectedDeliveryDate(),text(order.notes()),order.orderDiscountType(),zero(order.orderDiscountValue()),taxName(order.defaultTaxName()),zero(order.defaultTaxRate()),id);
            db.update("DELETE FROM purchase_order_line WHERE order_id=?",id);
            var variants=new HashSet<Long>();
            for(var line:order.lines()){
                var variant=variant(line.barcode()); long variantId=((Number)variant.get("id")).longValue();
                if(!variants.add(variantId))throw conflict("Combine duplicate variants into one order line");
                db.update("INSERT INTO purchase_order_line(order_id,variant_id,description,tracking_mode,quantity,unit_cost,discount_type,discount_value,tax_name,tax_rate) VALUES(?,?,?,?,?,?,?,?,?,?)",id,variantId,variant.get("description"),variant.get("mode"),line.quantity(),line.cost(),line.discountType(),zero(line.discountValue()),line.taxName(),line.taxRate());
            }
            recalculate(id); return detail(id);
        });
    }

    @DeleteMapping("/{id}")
    public Map<String,Object> delete(@PathVariable long id) {
        TenantContext.requireTenantId();
        return tx.execute(s->{
            var rows=db.queryForList("SELECT po_number,status FROM purchase_order WHERE id=? FOR UPDATE",id);
            if(rows.isEmpty())throw new ApiException("Purchase order not found",HttpStatus.NOT_FOUND);
            String status=String.valueOf(rows.get(0).get("status"));
            Integer arrivals=db.queryForObject("SELECT count(*) FROM purchase_arrival a JOIN purchase_order_line l ON l.id=a.line_id WHERE l.order_id=?",Integer.class,id);
            if("RECEIVED".equals(status)||"COMPLETED".equals(status)||(arrivals!=null&&arrivals>0))throw conflict("Purchase orders linked to stock receipts cannot be deleted or cancelled");
            if("DRAFT".equals(status)){db.update("DELETE FROM purchase_order_line WHERE order_id=?",id);db.update("DELETE FROM purchase_order WHERE id=?",id);return Map.of("action","deleted");}
            throw conflict("Only draft purchase orders can be deleted");
        });
    }

    @GetMapping(value="/{id}/pdf",produces=MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pdf(@PathVariable long id) {
        TenantContext.requireTenantId(); var order=detail(id); String number=String.valueOf(order.get("poNumber"));
        try{return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+number+".pdf\"").contentType(MediaType.APPLICATION_PDF).body(renderPdf(order));}
        catch(Exception e){throw new ApiException("Could not generate purchase order PDF",HttpStatus.INTERNAL_SERVER_ERROR);}
    }
    private void updateReceivingStatus(long id){var x=db.queryForMap("SELECT sum(quantity) q,sum(received) r FROM purchase_order_line WHERE order_id=?",id);int q=((Number)x.get("q")).intValue(),r=((Number)x.get("r")).intValue();db.update("UPDATE purchase_order SET status=? WHERE id=?",r==q?"RECEIVED":r>0?"PARTIALLY_RECEIVED":"ORDERED",id);}
    @SuppressWarnings("unchecked") private byte[] renderPdf(Map<String,Object> order) throws Exception {
        try(var document=new PDDocument();var out=new ByteArrayOutputStream()){
            PDPage page=new PDPage(PDRectangle.A4);document.addPage(page); PDPageContentStream cs=new PDPageContentStream(document,page); float y=800;
            cs.setNonStrokingColor(20,47,96);cs.addRect(0,768,595,74);cs.fill();cs.setNonStrokingColor(246,200,73);cs.addRect(0,764,595,4);cs.fill();cs.setNonStrokingColor(255,255,255);
            y=pdfText(cs,36,811,10,PDType1Font.HELVETICA_BOLD,"STACK PORTAL  /  PURCHASING");
            y=pdfText(cs,36,786,18,PDType1Font.HELVETICA_BOLD,"PURCHASE ORDER");
            y=pdfText(cs,380,811,12,PDType1Font.HELVETICA_BOLD,String.valueOf(order.get("poNumber")));
            y=pdfText(cs,380,790,9,PDType1Font.HELVETICA,"Status: "+label(String.valueOf(order.get("status"))));cs.setNonStrokingColor(0,0,0);
            y=pdfText(cs,36,750,10,PDType1Font.HELVETICA_BOLD,"Supplier: "+String.valueOf(order.get("supplier")));
            y=pdfText(cs,36,734,9,PDType1Font.HELVETICA,"Order date: "+String.valueOf(order.get("orderedAt"))+"    Expected delivery: "+String.valueOf(order.get("expectedDeliveryDate")));
            y=700; String[] heads={"#","Product / SKU","Qty","Received","Unit cost","Discount","Tax","Line amount"}; float[] xs={36,55,260,300,350,415,470,515};
            cs.setNonStrokingColor(20,47,96);cs.addRect(30,693,535,22);cs.fill();cs.setNonStrokingColor(255,255,255);
            for(int i=0;i<heads.length;i++)pdfText(cs,xs[i],y,8,PDType1Font.HELVETICA_BOLD,heads[i]);cs.setNonStrokingColor(0,0,0); y-=20;
            int n=1; for(Map<String,Object> line:(List<Map<String,Object>>)order.get("lines")){
                if(y<90){pdfFooter(cs,page,document.getNumberOfPages());cs.close();page=new PDPage(PDRectangle.A4);document.addPage(page);cs=new PDPageContentStream(document,page);y=800;for(int i=0;i<heads.length;i++)pdfText(cs,xs[i],y,8,PDType1Font.HELVETICA_BOLD,heads[i]);y-=14;}
                pdfText(cs,xs[0],y,8,PDType1Font.HELVETICA,String.valueOf(n++)); pdfText(cs,xs[1],y,8,PDType1Font.HELVETICA,clip(String.valueOf(line.get("description"))+" / "+String.valueOf(line.get("sku")),32));
                pdfText(cs,xs[2],y,8,PDType1Font.HELVETICA,String.valueOf(line.get("quantity")));pdfText(cs,xs[3],y,8,PDType1Font.HELVETICA,String.valueOf(line.get("received")));pdfText(cs,xs[4],y,8,PDType1Font.HELVETICA,moneyText(line.get("cost")));pdfText(cs,xs[5],y,8,PDType1Font.HELVETICA,moneyText(line.get("lineDiscount")));pdfText(cs,xs[6],y,8,PDType1Font.HELVETICA,moneyText(line.get("lineTax")));pdfText(cs,xs[7],y,8,PDType1Font.HELVETICA,moneyText(line.get("lineTotal")));y-=16;
            }
            y-=12; pdfText(cs,360,y,10,PDType1Font.HELVETICA,"Subtotal: PKR "+moneyText(order.get("subtotal")));y-=16;pdfText(cs,360,y,10,PDType1Font.HELVETICA,"Discounts: PKR "+moneyText(order.get("discountTotal")));y-=16;pdfText(cs,360,y,10,PDType1Font.HELVETICA,"Total tax: PKR "+moneyText(order.get("taxTotal")));y-=18;pdfText(cs,360,y,12,PDType1Font.HELVETICA_BOLD,"Grand total: PKR "+moneyText(order.get("total")));y-=35;pdfText(cs,36,y,9,PDType1Font.HELVETICA_BOLD,"Notes");pdfText(cs,36,y-14,9,PDType1Font.HELVETICA,clip(String.valueOf(order.get("notes")),95));pdfFooter(cs,page,document.getNumberOfPages());cs.close();document.save(out);return out.toByteArray();
        }
    }
    private static float pdfText(PDPageContentStream cs,float x,float y,int size,PDType1Font font,String text)throws Exception{cs.beginText();cs.setFont(font,size);cs.newLineAtOffset(x,y);cs.showText(text==null?"":text.replaceAll("[^\\x20-\\x7E]","?"));cs.endText();return y;}
    private static void pdfFooter(PDPageContentStream cs,PDPage page,int number)throws Exception{pdfText(cs,36,32,8,PDType1Font.HELVETICA,"Purchase Order - authorized signature: ____________________");pdfText(cs,500,32,8,PDType1Font.HELVETICA,"Page "+number);}
    private static String moneyText(Object value){return String.format(Locale.ROOT,"%,.2f",value==null?0:((Number)value).doubleValue());}
    private static String clip(String text,int max){return text==null?"":text.length()>max?text.substring(0,max-1)+"…":text;}
    private static String label(String status){return status==null?"":status.replace('_',' ').toLowerCase(Locale.ROOT).replaceFirst("^.",status.substring(0,1).toUpperCase(Locale.ROOT));}
    private static BigDecimal discount(BigDecimal amount,String type,BigDecimal value){BigDecimal v=zero(value);BigDecimal d="PERCENTAGE".equalsIgnoreCase(type)?amount.multiply(v).divide(BigDecimal.valueOf(100),8,RoundingMode.HALF_UP):v;if(d.compareTo(amount)>0)throw invalid("Discount cannot exceed its applicable amount");return money(d);}
    private static BigDecimal zero(BigDecimal n){return n==null?BigDecimal.ZERO:n;}
    private static BigDecimal money(BigDecimal n){return n.setScale(2,RoundingMode.HALF_UP);}
    private static String normalStatus(String s){if(s==null || (!"DRAFT".equalsIgnoreCase(s) && !"ORDERED".equalsIgnoreCase(s))) throw invalid("Status must be DRAFT or ORDERED"); return s.toUpperCase(Locale.ROOT);}
    private static String taxName(String s){return s==null||s.isBlank()?"No tax":s;}
    private static String text(String s){return s==null?"":s.trim();}
}
