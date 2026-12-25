import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { appConfig } from '../../core/config/app-config';

export interface Customer { id?: number; type: 'INDIVIDUAL'|'COMPANY'; name: string; contactPerson: string; mobile: string; address: string; notes: string; active?: boolean; createdAt?: string; }
@Injectable({providedIn:'root'})
export class CustomersService {
  private readonly url=appConfig.apiBaseUrl+'/customers';
  constructor(private http:HttpClient) {}
  list(page:number,size:number,search:string,type:string,status:string) { return this.http.get<{rows:Customer[];total:number}>(this.url,{params:{page,size,search,type,status}}); }
  get(id:number) { return this.http.get<Customer>(`${this.url}/${id}`); }
  create(customer:Customer) { return this.http.post<Customer>(this.url,customer); }
  update(id:number,customer:Customer) { return this.http.put<Customer>(`${this.url}/${id}`,customer); }
  status(id:number,active:boolean) { return this.http.patch<Customer>(`${this.url}/${id}/status`,{active}); }
}
