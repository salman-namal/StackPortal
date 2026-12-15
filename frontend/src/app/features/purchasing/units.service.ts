import {Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {appConfig} from '../../core/config/app-config';

export interface Unit { id?:number; name:string; description?:string; shortCode?:string; defaultUnit?:boolean; createdAt?:string; }
@Injectable({providedIn:'root'})
export class UnitsService {
  private readonly url=appConfig.apiBaseUrl+'/directory/units';
  constructor(private http:HttpClient){}
  list(query:{page:number;size:number;search?:string}) { return this.http.get<{total:number;rows:Unit[]}>(this.url,{params:{page:query.page,size:query.size,search:query.search||''}}); }
  get(id:number){return this.http.get<Unit>(`${this.url}/${id}`);}
  create(unit:Unit){return this.http.post<Unit>(this.url,unit);}
  update(id:number,unit:Unit){return this.http.put<Unit>(`${this.url}/${id}`,unit);}
  remove(id:number){return this.http.delete(`${this.url}/${id}`);}
  removeMany(ids:number[]){return this.http.delete(this.url,{body:{ids}});}
}
