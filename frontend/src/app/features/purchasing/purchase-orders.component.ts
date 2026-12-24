import {CommonModule} from '@angular/common';
import {Component, ElementRef, OnDestroy, OnInit, ViewChild} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {HttpClient} from '@angular/common/http';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {firstValueFrom} from 'rxjs';
import {appConfig} from '../../core/config/app-config';
import {DataTableAction,DataTableActionEvent,DataTableColumn,DataTableComponent,DataTableFilter} from '../../shared/components/data-table/data-table.component';
import {ConfirmationDialogService} from '../../shared/components/confirmation-dialog/confirmation-dialog.service';
import {ToastService} from '../../core/services/toast.service';

function requestKey(){const b=crypto.getRandomValues(new Uint8Array(16));b[6]=(b[6]&15)|64;b[8]=(b[8]&63)|128;const h=Array.from(b,x=>x.toString(16).padStart(2,'0')).join('');return `${h.slice(0,8)}-${h.slice(8,12)}-${h.slice(12,16)}-${h.slice(16,20)}-${h.slice(20)}`;}
interface ProductHit {id:number;barcode:string;sku:string;description:string;unitName:string;unitCode:string;purchaseCost:number;mode:string}
interface OrderLine extends ProductHit {quantity:number;cost:number;discountType:string;discountValue:number;taxName?:string;taxRate?:number;received?:number;lineTotal?:number}
interface Summary {id:number;poNumber:string;supplier:string;orderedAt:string;expectedDeliveryDate?:string;status:string;ordered:number;received:number;total:number}
interface Order extends Summary {notes:string;subtotal:number;discountTotal:number;taxTotal:number;orderDiscountType?:string;orderDiscountValue?:number;defaultTaxName?:string;defaultTaxRate?:number;lines:OrderLine[]}

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink,DataTableComponent],templateUrl:'./purchase-orders.component.html',styleUrls:['../tenants/pages/tenant-form.component.scss','./purchase-orders.component.scss']})
export class PurchaseOrdersComponent implements OnInit,OnDestroy {
  readonly url=appConfig.apiBaseUrl+'/purchase-orders'; page:'list'|'create'|'edit'|'detail'='list'; orders:Summary[]=[]; total=0; order?:Order;
  selected?:Summary;
  listPage=0; listSize=10;
  readonly columns:DataTableColumn[]=[{key:'poNumber',label:'Purchase Order'},{key:'supplier',label:'Supplier'},{key:'orderedAt',label:'Order Date',format:v=>v?new Date(String(v)).toLocaleDateString():''},{key:'expectedDeliveryDate',label:'Expected Delivery',format:v=>v?new Date(String(v)).toLocaleDateString():'—'},{key:'status',label:'Status',badge:true},{key:'received',label:'Received',format:(v,row)=>`${v} / ${row['ordered']}`},{key:'total',label:'Grand Total (PKR)',format:v=>Number(v||0).toLocaleString()}];
  readonly actions:DataTableAction[]=[{key:'view',label:'View purchase order',icon:'visibility'},{key:'edit',label:'Edit',icon:'edit',visible:r=>r['status']==='DRAFT'},{key:'place',label:'Place order',icon:'send',visible:r=>r['status']==='DRAFT'},{key:'download',label:'Download purchase order',icon:'download'},{key:'complete',label:'Complete order',icon:'task_alt',visible:r=>['RECEIVED','PARTIALLY_RECEIVED'].includes(String(r['status']))},{key:'cancel',label:'Cancel order',icon:'cancel',danger:true,visible:r=>r['status']==='ORDERED'&&Number(r['received'])===0},{key:'delete',label:'Delete draft',icon:'delete',danger:true,visible:r=>r['status']==='DRAFT'}];
  readonly statusFilters:DataTableFilter[]=[{key:'status',label:'Status',selected:'',options:[{label:'Draft',value:'DRAFT'},{label:'Ordered',value:'ORDERED'},{label:'Partially Received',value:'PARTIALLY_RECEIVED'},{label:'Received',value:'RECEIVED'},{label:'Completed',value:'COMPLETED'},{label:'Cancelled',value:'CANCELLED'}]}];
  stores:{id:number;name:string;code:string}[]=[]; supplier=''; orderDate=this.today(); expectedDeliveryDate=''; notes=''; status='DRAFT'; defaultTaxName='GST'; defaultTaxRate=0; orderDiscountType='PERCENTAGE'; orderDiscountValue=0;
  query=''; statusFilter=''; productQuery=''; hits:ProductHit[]=[]; lines:OrderLine[]=[]; busy=false; error=''; private debounce?:ReturnType<typeof setTimeout>;
  arrival?:{line:OrderLine;quantity:number;identifiers:string;key:string};
  allArrivals?:{line:OrderLine;quantity:number;identifiers:string;key:string}[];
  @ViewChild('arrivalQuantity') set arrivalQuantity(input:ElementRef<HTMLInputElement>|undefined){if(input)setTimeout(()=>input.nativeElement.focus());}
  constructor(private http:HttpClient,private route:ActivatedRoute,public router:Router,private confirmation:ConfirmationDialogService,private toast:ToastService){}
  ngOnInit(){this.page=this.route.snapshot.data['page'];this.load();}
  ngOnDestroy(){if(this.debounce)clearTimeout(this.debounce);}
  today(){return new Date().toISOString().slice(0,10)}
  async load(){await this.run(async()=>{if(this.page==='list'){const r=await firstValueFrom(this.http.get<{total:number;rows:Summary[]}>(this.url,{params:{search:this.query,status:this.statusFilter,page:this.listPage,size:this.listSize}}));this.orders=r.rows;this.total=r.total;this.selected=this.orders[0];}if(this.page==='create'||this.page==='edit')this.stores=await firstValueFrom(this.http.get<{id:number;name:string;code:string}[]>(appConfig.apiBaseUrl+'/directory/stores/options'));if(this.page==='detail'||this.page==='edit'){this.order=await firstValueFrom(this.http.get<Order>(`${this.url}/${this.route.snapshot.paramMap.get('id')}`));if(this.page==='edit')this.populate(this.order);}});}
  async run(work:()=>Promise<void>){if(this.busy)return;this.busy=true;this.error='';try{await work()}catch(e){const response=(e as any)?.error;const fields=response?.data;if(response?.message==='Validation failed'&&fields&&typeof fields==='object'&&!Array.isArray(fields)){const details=Object.entries(fields).map(([field,message])=>`${this.validationField(field)}: ${message}`).join('; ');this.error=details?`Please check ${details}`:response.message;}else this.error=response?.message||'Could not complete the request.'}finally{this.busy=false}}
  private validationField(field:string){const match=field.match(/^lines\[(\d+)\]\.(.+)$/);if(match){const names:Record<string,string>={barcode:'product barcode',quantity:'quantity',cost:'unit cost',discountValue:'discount',taxName:'tax name',taxRate:'tax rate'};return `Item ${Number(match[1])+1} ${names[match[2]]||match[2]}`;}const names:Record<string,string>={supplier:'Supplier / Store',lines:'Order items',orderDiscountValue:'Order discount',defaultTaxName:'Default tax name',defaultTaxRate:'Default tax rate',notes:'Notes'};return names[field]||field;}
  searchProducts(){if(this.debounce)clearTimeout(this.debounce);this.debounce=setTimeout(()=>this.run(async()=>{const r=await firstValueFrom(this.http.get<{rows:ProductHit[]}>(`${this.url}/products/search`,{params:{q:this.productQuery,page:0,size:20}}));this.hits=r.rows;}),250)}
  add(hit:ProductHit){const index=this.lines.findIndex(x=>x.barcode===hit.barcode);if(index>=0){const [existing]=this.lines.splice(index,1);existing.quantity++;this.lines.unshift(existing);}else this.lines.unshift({...hit,quantity:1,cost:Number(hit.purchaseCost||0),discountType:'PERCENTAGE',discountValue:0});this.productQuery='';this.hits=[];}
  remove(i:number){this.lines.splice(i,1)}
  calc(line:OrderLine){const gross=Number(line.quantity||0)*Number(line.cost||0);const d=line.discountType==='PERCENTAGE'?gross*Number(line.discountValue||0)/100:Number(line.discountValue||0);const net=Math.max(0,gross-d);const rate=line.taxRate??this.defaultTaxRate;return net+(net*Number(rate||0)/100)}
  get subtotal(){return this.lines.reduce((n,l)=>n+l.quantity*l.cost,0)} get lineDiscounts(){return this.lines.reduce((n,l)=>n+(l.discountType==='PERCENTAGE'?l.quantity*l.cost*l.discountValue/100:l.discountValue),0)} get overallDiscount(){const base=Math.max(0,this.subtotal-this.lineDiscounts);return this.orderDiscountType==='PERCENTAGE'?base*this.orderDiscountValue/100:this.orderDiscountValue} get grandTotal(){return this.lines.reduce((n,l)=>n+this.calc(l),0)-this.overallDiscount}
  async save(target:'DRAFT'|'ORDERED'){if(this.busy)return;if(target==='ORDERED'&&!await this.confirmation.confirm({type:'success',title:'Place Order?',message:'Place this order? It will no longer be editable.',confirmText:'Yes, Place Order'}))return;this.run(async()=>{const body={key:requestKey(),supplier:this.supplier,orderDate:this.orderDate,expectedDeliveryDate:this.expectedDeliveryDate||null,notes:this.notes,status:target,orderDiscountType:this.orderDiscountType,orderDiscountValue:this.orderDiscountValue,defaultTaxName:this.defaultTaxName,defaultTaxRate:this.defaultTaxRate,lines:this.lines.map(l=>({barcode:l.barcode,quantity:l.quantity,cost:l.cost,discountType:l.discountType,discountValue:l.discountValue,taxName:l.taxName||null,taxRate:l.taxRate??null,arrival:null}))};const order=await firstValueFrom(this.page==='edit'?this.http.put<Order>(`${this.url}/${this.order!.id}`,body):this.http.post<Order>(this.url,body));this.toast.success(target==='ORDERED'?'Purchase order placed.':'Draft saved.');await this.router.navigate(['/dashboard/purchase-orders/view',order.id]);});}
  startArrival(line:OrderLine){this.error='';this.arrival={line,quantity:Math.max(1,line.quantity-(line.received||0)),identifiers:'',key:requestKey()};}
  closeArrival(){if(!this.busy){this.arrival=undefined;this.error='';}}
  startAllArrivals(){if(!this.order||this.busy)return;this.error='';this.allArrivals=this.order.lines.filter(l=>(l.received||0)<l.quantity).map(line=>({line,quantity:line.quantity-(line.received||0),identifiers:'',key:requestKey()}));}
  closeAllArrivals(){if(!this.busy){this.allArrivals=undefined;this.error='';}}
  postAllArrivals(){if(!this.order||!this.allArrivals?.length)return;const arrivals=this.allArrivals;this.run(async()=>{this.order=await firstValueFrom(this.http.post<Order>(`${this.url}/${this.order!.id}/arrivals/all`,{lines:arrivals.map(a=>({lineId:a.line.id,arrival:{key:a.key,quantity:a.quantity,identifiers:a.identifiers.split(/\r?\n/).map(x=>x.trim()).filter(Boolean)}}))}));this.allArrivals=undefined;this.toast.success('All remaining items received. Complete the order to update stock.');});}
  postArrival(){const a=this.arrival;if(!a||!this.order)return;this.run(async()=>{this.order=await firstValueFrom(this.http.post<Order>(`${this.url}/${this.order!.id}/lines/${a.line.id}/arrivals`,{key:a.key,quantity:a.quantity,identifiers:a.identifiers.split(/\r?\n/).map(x=>x.trim()).filter(Boolean)}));this.arrival=undefined;this.toast.success('Items received successfully.');});}
  statusClass(status:string){return status.toLowerCase().replaceAll('_','-');}
  get totalPages(){return Math.ceil(this.total/this.listSize);}
  countStatus(status:string){return this.orders.filter(order=>order.status===status).length;}
  totalUnits(){return this.lines.reduce((total,line)=>total+Number(line.quantity||0),0);}
  populate(o:Order){this.supplier=o.supplier;this.orderDate=o.orderedAt?.slice(0,10)||this.today();this.expectedDeliveryDate=o.expectedDeliveryDate||'';this.notes=o.notes||'';this.status=o.status;this.defaultTaxName=o.defaultTaxName||'No tax';this.defaultTaxRate=Number(o.defaultTaxRate||0);this.orderDiscountType=o.orderDiscountType||'PERCENTAGE';this.orderDiscountValue=Number(o.orderDiscountValue||0);this.lines=o.lines.map(l=>({...l,quantity:Number(l.quantity),cost:Number(l.cost),discountValue:Number(l.discountValue||0),taxRate:l.taxRate==null?undefined:Number(l.taxRate)}));}
  download(id:number){this.run(async()=>{const blob=await firstValueFrom(this.http.get(`${this.url}/${id}/pdf`,{responseType:'blob'}));const link=document.createElement('a');link.href=URL.createObjectURL(blob);link.download=(this.order?.poNumber||`PO-${id}`)+'.pdf';link.click();URL.revokeObjectURL(link.href);});}
  downloadSelected(rows:Record<string,unknown>[]){const ids=rows.map(r=>Number(r['id'])).filter(Number.isSafeInteger);if(!ids.length)return;this.run(async()=>{const blob=await firstValueFrom(this.http.post(`${this.url}/pdf/bulk`,{ids},{responseType:'blob'}));const link=document.createElement('a');link.href=URL.createObjectURL(blob);link.download='purchase-orders.zip';link.click();setTimeout(()=>URL.revokeObjectURL(link.href),1000);});}
  async changeStatus(action:'place'|'cancel'|'complete'|'delete',id:number,number:string){
    if(this.busy)return;
    const options={place:{type:'success' as const,title:'Place Order?',message:`Place ${number}? It will no longer be editable.`,confirmText:'Yes, Place Order'},cancel:{type:'danger' as const,title:'Cancel Order?',message:`Cancel ${number}? This cannot be undone.`,confirmText:'Yes, Cancel Order'},complete:{type:'warning' as const,title:'Complete Order?',message:`Complete ${number} and add only received items to stock? Any unreceived items cannot be received after completion.`,confirmText:'Yes, Complete'},delete:{type:'danger' as const,title:'Delete Draft?',message:`Permanently delete ${number}? This cannot be undone.`,confirmText:'Yes, Delete',requiredText:number}};
    if(!await this.confirmation.confirm(options[action]))return;
    this.busy=true;this.error='';
    try{
      if(action==='delete')await firstValueFrom(this.http.delete(`${this.url}/${id}`));
      else this.order=await firstValueFrom(this.http.post<Order>(`${this.url}/${id}/${action}`,{}));
      this.toast.success(action==='delete'?'Draft deleted.':action==='place'?'Purchase order placed.':action==='cancel'?'Purchase order cancelled.':'Purchase order completed and stock posted.');
      if(action==='delete'&&this.page==='detail')await this.router.navigate(['/dashboard/purchase-orders']);
      if(action==='delete'&&this.page==='list'&&this.orders.length===1&&this.listPage>0)this.listPage--;
    }catch(e){this.error=(e as any)?.error?.message||'Could not complete the request.';this.toast.error(this.error)}finally{this.busy=false}
    if(this.page==='list')await this.load();
  }
  listAction(event:DataTableActionEvent){const id=Number(event.row['id']);if(!Number.isFinite(id))return;if(event.key==='view'||event.key==='edit')this.router.navigate(['/dashboard/purchase-orders',event.key,id]);else if(event.key==='download')this.download(id);else if(['place','cancel','complete','delete'].includes(event.key))this.changeStatus(event.key as 'place'|'cancel'|'complete'|'delete',id,String(event.row['poNumber']));}
  filterStatus(value:string){this.statusFilter=value;this.listPage=0;this.load();}
}
