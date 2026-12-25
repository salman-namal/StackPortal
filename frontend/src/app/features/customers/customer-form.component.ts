import {CommonModule} from '@angular/common';
import {Component,OnInit} from '@angular/core';
import {FormsModule,NgForm} from '@angular/forms';
import {ActivatedRoute,Router,RouterLink} from '@angular/router';
import {ToastService} from '../../core/services/toast.service';
import {Customer,CustomersService} from './customers.service';
import {SaleSummary,SalesService} from '../sales/sales.service';

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],styleUrl:'../tenants/pages/tenant-form.component.scss',templateUrl:'./customer-form.component.html'})
export class CustomerFormComponent implements OnInit {
  customer:Customer={type:'INDIVIDUAL',name:'',contactPerson:'',mobile:'',address:'',notes:''};id?:number;isView=false;loading=false;saving=false;submitted=false;error='';
  history:SaleSummary[]=[];historyTotal=0;historyPage=0;historyError='';
  constructor(private route:ActivatedRoute,private router:Router,private api:CustomersService,private toast:ToastService,private sales:SalesService){}
  get edit(){return !!this.id&&!this.isView} get title(){return this.isView?'Customer Details':this.edit?'Edit Customer':'Create Customer'}
  invalid(form:NgForm,name:string){const c=form.controls[name];return !!c&&c.invalid&&(c.touched||this.submitted)}
  ngOnInit(){const id=Number(this.route.snapshot.paramMap.get('id'));this.isView=this.route.snapshot.data['readOnly']===true;if(id){this.id=id;this.loading=true;this.api.get(id).subscribe({next:c=>{this.customer=c;this.loading=false;if(this.isView)this.loadHistory()},error:e=>{this.error=e.error?.message||'Unable to load customer.';this.loading=false}})}}
  loadHistory(){if(!this.id)return;this.historyError='';this.sales.list(this.historyPage,'',this.id).subscribe({next:r=>{this.history=r.rows;this.historyTotal=r.total},error:()=>this.historyError='Unable to load purchase history.'})}
  save(form:NgForm){this.submitted=true;this.error='';if(this.saving||form.invalid||!this.customer.name.trim())return;this.saving=true;const request=this.id?this.api.update(this.id,this.customer):this.api.create(this.customer);request.subscribe({next:()=>{this.toast.success('Customer saved successfully.');this.router.navigate(['/dashboard/customers'])},error:e=>{this.error=e.error?.message||'Unable to save customer.';this.saving=false}})}
  back(){this.router.navigate(['/dashboard/customers'])}
}
