import {CommonModule} from '@angular/common';
import {Component, OnInit} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {HttpClient} from '@angular/common/http';
import {Router, RouterLink} from '@angular/router';
import {firstValueFrom} from 'rxjs';
import {appConfig} from '../../core/config/app-config';

const headers=['Category','Brand','Product','Model','Variant','Cash price','Unit cost','Quantity','SKU','Barcode','Serial','IMEI 1','IMEI 2','Engine','Chassis'];
interface Summary {id:number;supplier:string;status:string}
interface Result {orderId:number;rows:number;units:number;variations:number}
@Component({
 standalone:true,imports:[CommonModule,FormsModule,RouterLink],
 styleUrls:['../tenants/pages/tenant-form.component.scss'],
 template:`<main class="tenant-page"><a routerLink="/dashboard/purchase-orders">Purchase orders</a><h1>Import Excel stock</h1>
 <fieldset class="form-card" [disabled]="busy"><button (click)="download()">Download Excel template</button>
 <p>Fill Entries using Examples as a guide. Use one row per tracked unit. Limit 1,000 units per import.</p>
 <label>Purchase order<select [(ngModel)]="orderId" (ngModelChange)="selectOrder()"><option [ngValue]="null">New supplier delivery</option>
 <option *ngFor="let o of orders" [ngValue]="o.id">PO #{{o.id}} · {{o.supplier}}</option></select></label>
 <label>Supplier<select [(ngModel)]="supplier" [disabled]="orderId!==null" (ngModelChange)="reset()"><option value="">Select store</option><option *ngFor="let s of stores" [value]="s.name">{{s.name}}</option></select></label>
 <a routerLink="/dashboard/stores">Manage supplier stores</a><label>Supplier invoice<input [(ngModel)]="invoice" (ngModelChange)="reset()"></label>
 <label>Purchase date<input type="date" [(ngModel)]="date" (ngModelChange)="reset()"></label>
 <label>Excel workbook<input type="file" accept=".xlsx" (change)="choose($event)"></label>
 <button [disabled]="!file || !supplier.trim() || !invoice.trim() || !date" (click)="preview()">Preview import</button>
 </fieldset><p role="alert" *ngIf="error">{{error}}</p>
 <section class="form-card" *ngIf="result"><h2>Ready to import</h2><p>{{result.rows}} rows · {{result.variations}} variations · {{result.units}} units from {{supplier}} · Invoice {{invoice}}</p>
 <button class="primary" [disabled]="busy" (click)="confirm()">Confirm and add stock</button></section></main>`
})
export class StockImportComponent implements OnInit {
 readonly api=appConfig.apiBaseUrl;
 stores:{id:number;name:string;code:string}[]=[]; orders:Summary[]=[]; orderId:number|null=null; supplier='';invoice='';date='';file?:File;
 result?:Result; busy=false;error=''; private batch?:object;
 constructor(private http:HttpClient,private router:Router){}
 ngOnInit(){this.run(async()=>{this.stores=await firstValueFrom(this.http.get<{id:number;name:string;code:string}[]>(this.api+'/directory/stores/options'));this.orders=(await firstValueFrom(this.http.get<Summary[]>(this.api+'/purchase-orders'))).filter(o=>o.status!=='Complete');});}
 reset(){this.result=undefined;this.batch=undefined;this.error='';}
 selectOrder(){this.supplier=this.orders.find(o=>o.id===this.orderId)?.supplier||'';this.reset();}
 choose(e:Event){this.file=(e.target as HTMLInputElement).files?.[0];this.reset();}
 private async run(task:()=>Promise<void>){this.busy=true;this.error='';try{await task();}catch(e:any){this.error=e?.error?.message||e?.message||'Request failed';}finally{this.busy=false;}}
 download(){return this.run(async()=>{
   const {Workbook}=await import('exceljs');const book=new Workbook();
   const entries=book.addWorksheet('Entries');const examples=book.addWorksheet('Examples');
   for(const sheet of [entries,examples]){sheet.addRow(headers);sheet.views=[{state:'frozen',ySplit:1}];
    sheet.columns.forEach((c,i)=>{c.width=19;if(i>=8)c.numFmt='@';});sheet.getRow(1).font={bold:true};}
   examples.addRow(['Phone','Example','Smartphone','A1','Black',50000,42000,1,'','','','012345678901234']);
   examples.addRow(['Bike','Example','Motorcycle','B1','Red',195000,180000,1,'','','','','','EN001','CH001']);
   const cats=await firstValueFrom(this.http.get<{name:string}[]>(this.api+'/products/categories'));
   const lookup=book.addWorksheet('Categories');cats.forEach(c=>lookup.addRow([c.name]));
   if(cats.length){book.definedNames.add('Categories!$A$1:$A$'+cats.length,'CategoryList');
    for(let n=2;n<=1001;n++)entries.getCell(n,1).dataValidation={type:'list',allowBlank:true,formulae:['CategoryList']};}
   const blob=new Blob([await book.xlsx.writeBuffer()],{type:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'});
   const url=URL.createObjectURL(blob);const link=document.createElement('a');link.href=url;link.download='stock-import.xlsx';link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
 });}
 preview(){this.reset();return this.run(async()=>{
   if(!this.file || this.file.size>3*1024*1024)throw Error('Select an XLSX workbook under 3 MB');
   const {Workbook}=await import('exceljs');const book=new Workbook();await book.xlsx.load(await this.file.arrayBuffer());
   const sheet=book.getWorksheet('Entries');if(!sheet||headers.some((h,i)=>sheet.getCell(1,i+1).text!==h))throw Error('Use the Entries sheet and original template headers');
   const rows:object[]=[];
   sheet.eachRow((r,n)=>{if(n===1)return;
     const values=headers.map((_,i)=>{const value=r.getCell(i+1).value;if(value==null)return '';
       if(typeof value==='string'||(typeof value==='number' && i<8))return String(value).trim();
       throw Error('Row '+n+': enter '+headers[i]+' as plain text');});
     if(values.every(v=>!v))return;
     const [category,brand,product,model,variant,price,cost,quantity,sku,barcode,serial,i1,i2,engine,chassis]=values;
     if(!category||!brand||!product||!model||![price,cost].every(v=>/^\d{1,12}(\.\d{1,2})?$/.test(v))||!/^\d+$/.test(quantity)||Number(quantity)<1)throw Error('Row '+n+': check product details, prices and quantity');
     if((i2&&!i1)||Boolean(engine)!==Boolean(chassis)||[serial,i1,engine].filter(Boolean).length>1||values.slice(10).some(v=>v.includes(',')))throw Error('Row '+n+': check tracking identifiers');
     rows.push({row:n,category,brand,product,model,variant,price,cost,quantity:Number(quantity),sku,barcode,tracking:serial?'SERIAL':i1?'IMEI':engine?'ENGINE_CHASSIS':'QUANTITY',identifiers:values.slice(10).filter(Boolean).join(',')});
   });
   if(!rows.length||rows.length>1000)throw Error('Enter 1 to 1000 rows');
   const hex=Array.from(crypto.getRandomValues(new Uint8Array(16)),b=>b.toString(16).padStart(2,'0')).join('');
   this.batch={key:[hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join('-'),supplier:this.supplier,invoice:this.invoice,date:this.date,orderId:this.orderId,rows};
   this.result=await firstValueFrom(this.http.post<Result>(this.api+'/stock-imports/preview',this.batch));
 });}
 confirm(){return this.run(async()=>{const r=await firstValueFrom(this.http.post<Result>(this.api+'/stock-imports',this.batch));await this.router.navigate(['/dashboard/purchase-orders/view',r.orderId]);});}
}
