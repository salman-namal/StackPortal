import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { appConfig } from '../../core/config/app-config';
export interface SupplierStore { id?:number; code?:string; name:string; phone:string; city:string; address:string; ownerName?:string; whatsapp?:string; alternatePhone?:string; email?:string; areaMarket?:string; province?:string; mapLink?:string; ntn?:string; strn?:string; notes?:string; active?:boolean; status?:'ACTIVE'|'INACTIVE'; createdAt?:string; updatedAt?:string; purchaseOrders?:{id:number;supplier:string;orderedAt:string;invoices:number;pending:number}[]; }
@Injectable({providedIn:'root'}) export class SupplierStoresService {
  private readonly url=appConfig.apiBaseUrl+'/directory/stores'; constructor(private http:HttpClient){}
  list(query:{page:number;size:number;search?:string;status?:string}) { return this.http.get<{total:number;rows:SupplierStore[]}>(this.url,{params:{page:query.page,size:query.size,search:query.search||'',status:query.status||''}}); }
  get(id:number){return this.http.get<SupplierStore>(this.url+'/'+id);} create(body:SupplierStore){return this.http.post<SupplierStore>(this.url,body);} update(id:number,body:SupplierStore){return this.http.put<SupplierStore>(this.url+'/'+id,body);} status(id:number,active:boolean){return this.http.patch<SupplierStore>(this.url+'/'+id+'/status',null,{params:{active}});} remove(id:number){return this.http.delete(this.url+'/'+id);} removeMany(ids:number[]){return this.http.delete(this.url,{body:{ids}});}
}
