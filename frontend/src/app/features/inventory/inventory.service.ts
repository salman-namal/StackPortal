import {Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {appConfig} from '../../core/config/app-config';

export interface InventoryVariant {id:number;name:string;sku:string;barcode:string;mode:string;available:number}
export interface InventoryUnit {id:number;identifiers:string}
export interface Adjustment {id:number;adjustmentNumber:string;type:string;quantity:number;reason:string;createdBy:string;createdAt:string;product:string;sku:string;barcode:string;reversed:boolean;reversal?:{reason:string;createdBy:string;createdAt:string}[];units?:InventoryUnit[]}
export interface InventoryDashboard {counts:{products:number;variations:number;available:number;pending:number;damaged:number;lost:number;supplierReturned:number;outOfStock:number};recentAdjustments:Adjustment[];recentOrders:{id:number;poNumber:string;supplier:string;completedAt:string|null}[];outOfStockItems:InventoryVariant[]}
@Injectable({providedIn:'root'})
export class InventoryService {
  private readonly url=appConfig.apiBaseUrl+'/inventory';
  constructor(private http:HttpClient){}
  dashboard(){return this.http.get<InventoryDashboard>(`${this.url}/dashboard`);}
  variants(search:string){return this.http.get<InventoryVariant[]>(`${this.url}/variants`,{params:{search}});}
  units(id:number){return this.http.get<InventoryUnit[]>(`${this.url}/variants/${id}/units`);}
  list(page:number,size:number,search:string,type:string){return this.http.get<{total:number;rows:Adjustment[]}>(`${this.url}/adjustments`,{params:{page,size,search,type}});}
  get(id:number){return this.http.get<Adjustment>(`${this.url}/adjustments/${id}`);}
  create(body:{key:string;type:string;variantId:number;quantity:number;reason:string;unitIds:number[]}){return this.http.post<Adjustment>(`${this.url}/adjustments`,body);}
  reverse(id:number,reason:string){return this.http.post<Adjustment>(`${this.url}/adjustments/${id}/reverse`,{reason});}
}
