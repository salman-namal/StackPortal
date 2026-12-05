import {CommonModule} from '@angular/common';
import {Component,OnInit} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {ActivatedRoute} from '@angular/router';
import {HttpClient} from '@angular/common/http';
import {firstValueFrom} from 'rxjs';
import {appConfig} from '../../core/config/app-config';

interface Entry {id?:number;name:string;city?:string;phone?:string;address?:string;tracking?:string;orders?:number}
@Component({
 standalone:true,imports:[CommonModule,FormsModule],styleUrls:['../tenants/pages/tenant-form.component.scss','./purchase-orders.component.scss'],
 template:`<main class="tenant-page"><header class="page-header"><h1>{{stores?'Supplier stores':'Categories'}}</h1>
 <button class="primary" [disabled]="busy" (click)="edit()">Add {{stores?'store':'category'}}</button></header>
 <p role="alert" *ngIf="error">{{error}}</p>
 <form class="form-card" *ngIf="draft as d" #form="ngForm" (ngSubmit)="save(d)"><fieldset [disabled]="busy">
 <label>Name<input required name="name" [maxlength]="stores?160:100" [(ngModel)]="d.name"></label>
 <ng-container *ngIf="stores"><label>City<input name="city" maxlength="100" [(ngModel)]="d.city"></label>
 <label>Phone<input name="phone" maxlength="40" [(ngModel)]="d.phone"></label>
 <label>Address<input name="address" maxlength="250" [(ngModel)]="d.address"></label></ng-container>
 <label *ngIf="!stores">Stock tracking<select name="tracking" [(ngModel)]="d.tracking">
 <option value="QUANTITY">Quantity</option><option value="SERIAL">Serial number</option><option value="IMEI">IMEI</option>
 <option value="ENGINE_CHASSIS">Engine and chassis</option></select></label>
 <button type="submit" [disabled]="form.invalid || !d.name.trim()">Save</button>
 <button type="button" (click)="draft=undefined">Cancel</button></fieldset></form>
 <section class="form-card"><table><thead><tr><th>Name</th><th>{{stores?'Contact':'Tracking'}}</th><th *ngIf="stores">Orders</th><th>Actions</th></tr></thead>
 <tbody><tr *ngFor="let e of entries"><td>{{e.name}}</td><td>{{stores?[e.city,e.phone,e.address].filter(nonempty).join(' · '):e.tracking}}</td>
 <td *ngIf="stores">{{e.orders}}</td><td><button [disabled]="busy" (click)="edit(e)">Edit</button>
 <button [disabled]="busy" (click)="remove(e)">Delete</button></td></tr></tbody></table>
 <p *ngIf="!entries.length && !busy">No records yet.</p></section></main>`
})
export class DirectoryComponent implements OnInit {
 stores=false;url='';entries:Entry[]=[];draft?:Entry;busy=false;error='';
 nonempty=(value:unknown)=>Boolean(value);
 constructor(private route:ActivatedRoute,private http:HttpClient){}
 ngOnInit(){this.stores=this.route.snapshot.data['kind']==='stores';this.url=appConfig.apiBaseUrl+'/directory/'+(this.stores?'stores':'categories');this.run(()=>this.refresh());}
 private async refresh(){this.entries=await firstValueFrom(this.http.get<Entry[]>(this.url));}
 private async run(job:()=>Promise<void>){this.busy=true;this.error='';try{await job();}catch(e:any){this.error=e?.error?.message||'Request failed';}finally{this.busy=false;}}
 edit(e?:Entry){this.error='';this.draft=e?{...e}:{name:'',city:'',phone:'',address:'',tracking:'QUANTITY'};}
 save(d:Entry){this.run(async()=>{const body=this.stores?{name:d.name,city:d.city,phone:d.phone,address:d.address}:{name:d.name,tracking:d.tracking};
 await firstValueFrom(d.id?this.http.put(this.url+'/'+d.id,body):this.http.post(this.url,body));this.draft=undefined;await this.refresh();});}
 remove(e:Entry){if(window.confirm('Delete '+e.name+'?'))this.run(async()=>{await firstValueFrom(this.http.delete(this.url+'/'+e.id));this.draft=undefined;await this.refresh();});}
}
