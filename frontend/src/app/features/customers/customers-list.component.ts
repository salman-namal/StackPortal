import {CommonModule} from '@angular/common';
import {Component, OnDestroy, OnInit} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {Router} from '@angular/router';
import {Subject, debounceTime, distinctUntilChanged, takeUntil} from 'rxjs';
import {DataTableAction, DataTableActionEvent, DataTableColumn, DataTableComponent} from '../../shared/components/data-table/data-table.component';
import {ConfirmationDialogService} from '../../shared/components/confirmation-dialog/confirmation-dialog.service';
import {ToastService} from '../../core/services/toast.service';
import {AuthService} from '../../core/services/auth.service';
import {CustomersService} from './customers.service';

@Component({standalone:true,imports:[CommonModule,FormsModule,DataTableComponent],styleUrl:'../tenants/pages/tenants-list.component.scss',template:`
<main class="tenants-page"><header><div><p>CUSTOMER DIRECTORY</p><h1>Customers</h1><span>Manage your customers and companies.</span></div></header>
<div class="customer-filters"><label>Type <select [(ngModel)]="type" (change)="page=0;load()"><option value="">All types</option><option value="INDIVIDUAL">Individual</option><option value="COMPANY">Company / Shop</option></select></label>
<label>Status <select [(ngModel)]="status" (change)="page=0;load()"><option value="">All statuses</option><option value="ACTIVE">Active</option><option value="INACTIVE">Inactive</option></select></label></div>
<app-data-table [columns]="columns" [rows]="rows" [actions]="actions" [loading]="loading" [error]="error" [page]="page" [pageSize]="size" [totalElements]="total" [totalPages]="pages" [first]="page===0" [last]="page+1>=pages" [searchValue]="search" entityName="customers" [showCreate]="canManage" createButtonText="Create Customer" [createIconOnly]="true" [refreshIconOnly]="true" (searchChange)="searches.next($event.trim())" (pageChange)="page=$event;load()" (pageSizeChange)="size=$event;page=0;load()" (create)="create()" (action)="act($event)" (refresh)="load()"/></main>`,styles:[`.customer-filters{display:flex;gap:16px;flex-wrap:wrap;margin:0 0 16px}.customer-filters label{display:flex;align-items:center;gap:8px}.customer-filters select{padding:8px;border:1px solid var(--border-color,#cbd5e1);border-radius:6px;background:var(--surface-color,transparent);color:inherit}`]})
export class CustomersListComponent implements OnInit,OnDestroy {
  readonly columns:DataTableColumn[]=[{key:'name',label:'Name',avatar:true},{key:'typeLabel',label:'Type'},{key:'mobile',label:'Mobile'},{key:'statusLabel',label:'Status'}];
  get canManage(){return this.auth.hasRole('ADMIN')||this.auth.hasRole('MANAGER');}
  get actions():DataTableAction[]{return this.canManage?[{key:'view',label:'View',icon:'visibility'},{key:'edit',label:'Edit',icon:'edit'},{key:'status',label:'Change status',icon:'toggle_on'}]:[{key:'view',label:'View',icon:'visibility'}];}
  rows:any[]=[]; loading=false;error:string|null=null;page=0;size=10;total=0;search='';type='';status='';readonly searches=new Subject<string>();private dead=new Subject<void>();
  get pages(){return Math.ceil(this.total/this.size)}
  constructor(private api:CustomersService,private router:Router,private confirm:ConfirmationDialogService,private toast:ToastService,private auth:AuthService){}
  ngOnInit(){this.searches.pipe(debounceTime(300),distinctUntilChanged(),takeUntil(this.dead)).subscribe(v=>{this.search=v;this.page=0;this.load()});this.load()}
  ngOnDestroy(){this.dead.next();this.dead.complete()}
  load(){this.loading=true;this.error=null;this.api.list(this.page,this.size,this.search,this.type,this.status).pipe(takeUntil(this.dead)).subscribe({next:r=>{this.rows=r.rows.map(c=>({...c,typeLabel:c.type==='COMPANY'?'Company / Shop':'Individual',statusLabel:c.active?'Active':'Inactive'}));this.total=r.total;this.loading=false},error:e=>{this.error=e.error?.message||'Unable to load customers.';this.loading=false}})}
  create(){if(this.canManage)this.router.navigate(['/dashboard/customers/create'])}
  async act(event:DataTableActionEvent){const id=Number(event.row['id']);if(!id)return;if(event.key==='view'||event.key==='edit'){this.router.navigate(['/dashboard/customers',event.key,id]);return}if(event.key==='status'&&this.canManage){const active=!event.row['active'];if(await this.confirm.confirm({title:active?'Activate customer?':'Deactivate customer?',message:active?'This customer can be selected again.':'This customer will no longer be available for new sales.',confirmText:active?'Activate':'Deactivate'})){this.api.status(id,active).subscribe({next:()=>{this.toast.success('Customer status updated.');this.load()},error:e=>this.toast.error(e.error?.message||'Unable to update status.')})}}}
}
