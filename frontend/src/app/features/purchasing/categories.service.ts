import {Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {appConfig} from '../../core/config/app-config';

export interface Category { id?:number; code?:string; name:string; description?:string; createdAt?:string; productCount?:number; }
@Injectable({providedIn:'root'})
export class CategoriesService {
  private readonly url=appConfig.apiBaseUrl+'/directory/categories';
  constructor(private http:HttpClient){}
  list(query:{page:number;size:number;search?:string}) { return this.http.get<{total:number;rows:Category[]}>(this.url,{params:{page:query.page,size:query.size,search:query.search||''}}); }
  get(id:number){return this.http.get<Category>(`${this.url}/${id}`);}
  create(category:Category){return this.http.post<Category>(this.url,category);}
  update(id:number,category:Category){return this.http.put<Category>(`${this.url}/${id}`,category);}
  remove(id:number){return this.http.delete(`${this.url}/${id}`);}
  removeMany(ids:number[]){return this.http.delete(this.url,{body:{ids}});}
}
