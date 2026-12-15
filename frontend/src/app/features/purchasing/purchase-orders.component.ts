import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { appConfig } from '../../core/config/app-config';

// Also support showroom LAN installations served over plain HTTP.
function requestKey(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  const hex = Array.from(bytes, n => n.toString(16).padStart(2,'0')).join('');
  return [hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join('-');
}

interface Summary {
  id:number; supplier:string; orderedAt:string; ordered:number; received:number; total:number; status:string;
}
interface Variant { barcode:string; description:string; mode:string; }
interface Line extends Variant { id:number; quantity:number; received:number; cost:number; }
interface Order extends Summary { lines:Line[]; invoices?:{invoice:string;date:string}[]; }
interface Draft extends Variant { quantity:number; cost:number|null; identifiers:string; key:string; }
@Component({
  standalone:true, imports:[CommonModule,FormsModule,RouterLink],
  templateUrl:'./purchase-orders.component.html',
  styleUrls:['../tenants/pages/tenant-form.component.scss','./purchase-orders.component.scss']
})
export class PurchaseOrdersComponent implements OnInit {
  readonly url = appConfig.apiBaseUrl+'/purchase-orders';
  readonly createKey = requestKey();
  page:'list'|'create'|'detail' = 'list';
  orders:Summary[] = [];
  order?:Order;
  stores:{id:number;name:string;code:string}[]=[];
  supplier=''; barcode=''; lines:Draft[]=[]; spot=false;
  busy=false; error='';
  arrival?:{line:Line; quantity:number; identifiers:string; key:string};

  constructor(private http:HttpClient,private route:ActivatedRoute,private router:Router) {}
  ngOnInit() {
    this.page=this.route.snapshot.data['page'];
    this.run(async () => {
      if (this.page==='create') this.stores=await firstValueFrom(this.http.get<{id:number;name:string;code:string}[]>(appConfig.apiBaseUrl+'/directory/stores/options'));
      if (this.page==='list') this.orders=await firstValueFrom(this.http.get<Summary[]>(this.url));
      if (this.page==='detail') this.order=await firstValueFrom(this.http.get<Order>(this.url+'/'+this.route.snapshot.paramMap.get('id')));
    });
  }
  async run(task:()=>Promise<void>) {
    if (this.busy) return;
    this.busy=true; this.error='';
    try { await task(); }
    catch(e) { this.error=(e as {error?:{message?:string}})?.error?.message || 'Could not complete the request. Check your connection and retry.'; }
    finally { this.busy=false; }
  }
  scan() {
    const barcode=this.barcode.trim();
    if (!barcode) return;
    this.run(async () => {
      const v=await firstValueFrom(this.http.get<Variant>(this.url+'/variant',{params:{barcode}}));
      const existing=this.lines.find(l=>l.barcode===v.barcode);
      if (existing) existing.quantity++;
      else this.lines.push({...v,quantity:1,cost:null,identifiers:'',key:requestKey()});
      this.barcode='';
    });
  }
  hint(mode:string) {
    if (mode==='IMEI') return 'One phone per line: IMEI or IMEI1,IMEI2';
    if (mode==='ENGINE_CHASSIS') return 'One bike per line: engine,chassis';
    return 'One serial number per line';
  }
  items(key:string, quantity:number, text:string) {
    return {key,quantity,identifiers:text.split(/\r?\n/).map(x=>x.trim()).filter(Boolean)};
  }
  save() {
    this.run(async () => {
      const lines=this.lines.map(l=>({barcode:l.barcode,quantity:l.quantity,cost:l.cost,
        arrival:this.spot?this.items(l.key,l.quantity,l.identifiers):null}));
      const saved=await firstValueFrom(this.http.post<Order>(this.url,{key:this.createKey,supplier:this.supplier,lines}));
      await this.router.navigate(['/dashboard/purchase-orders/view',saved.id]);
    });
  }
  startArrival(line:Line) {
    this.error='';
    this.arrival={line,quantity:line.quantity-line.received,identifiers:'',key:requestKey()};
  }
  postArrival() {
    const a=this.arrival, order=this.order;
    if (!a || !order) return;
    this.run(async () => {
      this.order=await firstValueFrom(this.http.post<Order>(this.url+'/'+order.id+'/lines/'+a.line.id+'/arrivals',
        this.items(a.key,a.quantity,a.identifiers)));
      this.arrival=undefined;
    });
  }
}
