import {Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {appConfig} from '../../core/config/app-config';
export interface SaleProduct {id:number;name:string;sku:string;barcode:string;mode:string;price:number;available:number}
export interface SaleUnit {id:number;identifiers:string}
export interface SaleSummary {id:number;invoiceNumber:string;customerName:string;customerPhone:string;total:number;createdAt:string}
export interface SaleDetail extends SaleSummary {subtotal:number;discount:number;received:number;change:number;notes:string;createdBy:string;lines:{name:string;sku:string;barcode:string;mode:string;quantity:number;price:number;total:number;identifiers:string}[]}
@Injectable({providedIn:'root'}) export class SalesService {
 private url=appConfig.apiBaseUrl+'/sales'; constructor(private http:HttpClient){}
 products(search:string){return this.http.get<SaleProduct[]>(this.url+'/products',{params:{search}})}
 units(id:number){return this.http.get<SaleUnit[]>(`${this.url}/variants/${id}/units`)}
 lookup(phone:string){return this.http.get<{found:boolean;customer?:{id:number;name:string;mobile:string;active:boolean;type:string}}>(this.url+'/customers/lookup',{params:{phone}})}
 create(body:unknown){return this.http.post<SaleDetail>(this.url,body)}
 list(page=0,search='',customerId?:number){return this.http.get<{rows:SaleSummary[];total:number}>(this.url,{params:{page,size:20,search,...(customerId?{customerId}:{})}})}
 detail(id:number){return this.http.get<SaleDetail>(`${this.url}/${id}`)}
}
