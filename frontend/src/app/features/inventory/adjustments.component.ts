import {CommonModule} from '@angular/common';
import {Component,OnInit} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {ActivatedRoute,Router,RouterLink} from '@angular/router';
import {firstValueFrom} from 'rxjs';
import {DataTableAction,DataTableActionEvent,DataTableColumn,DataTableComponent,DataTableFilter} from '../../shared/components/data-table/data-table.component';
import {ConfirmationDialogService} from '../../shared/components/confirmation-dialog/confirmation-dialog.service';
import {ToastService} from '../../core/services/toast.service';
import {Adjustment,InventoryService,InventoryUnit,InventoryVariant} from './inventory.service';

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink,DataTableComponent],templateUrl:'./adjustments.component.html',styleUrl:'./inventory.component.scss'})
export class AdjustmentsComponent implements OnInit {
  page:'list'|'create'|'view'='list';rows:Record<string,unknown>[]=[];record?:Adjustment;loading=false;error='';total=0;listPage=0;size=10;search='';type='';
  productSearch='';variants:InventoryVariant[]=[];selected?:InventoryVariant;units:InventoryUnit[]=[];selectedUnits=new Set<number>();quantity=1;reason='';reversalReason='';adjustmentType='DAMAGED';requestKey=crypto.randomUUID();
  readonly columns:DataTableColumn[]=[{key:'adjustmentNumber',label:'Adjustment'},{key:'createdAt',label:'Date',format:v=>v?new Date(String(v)).toLocaleString():'—'},{key:'product',label:'Product'},{key:'sku',label:'SKU'},{key:'type',label:'Type',format:v=>String(v).replaceAll('_',' ')},{key:'quantity',label:'Quantity'},{key:'createdBy',label:'Created by'}];
  readonly actions:DataTableAction[]=[{key:'view',label:'View',icon:'visibility'}];
  filters:DataTableFilter[]=[{key:'type',label:'Type',options:[{label:'Damaged',value:'DAMAGED'},{label:'Lost',value:'LOST'},{label:'Supplier return',value:'SUPPLIER_RETURN'}]}];
  constructor(private api:InventoryService,private route:ActivatedRoute,public router:Router,private confirm:ConfirmationDialogService,private toast:ToastService){}
  ngOnInit(){this.page=this.route.snapshot.data['page'];if(this.page==='list'){this.type=this.route.snapshot.queryParamMap.get('type')||'';this.filters[0].selected=this.type;this.load();}if(this.page==='create')this.searchVariants();if(this.page==='view')this.loadDetail();}
  get pages(){return Math.ceil(this.total/this.size)}
  load(){this.loading=true;this.error='';this.api.list(this.listPage,this.size,this.search,this.type).subscribe({next:r=>{this.rows=r.rows.map(x=>({...x}));this.total=r.total;this.loading=false;},error:e=>{this.error=e.error?.message||'Unable to load adjustments.';this.loading=false;}});}
  loadDetail(){this.loading=true;this.api.get(Number(this.route.snapshot.paramMap.get('id'))).subscribe({next:r=>{this.record=r;this.loading=false;},error:e=>{this.error=e.error?.message||'Unable to load adjustment.';this.loading=false;}});}
  searchVariants(){this.api.variants(this.productSearch).subscribe({next:r=>this.variants=r,error:e=>this.error=e.error?.message||'Unable to load products.'});}
  choose(v:InventoryVariant){this.selected=v;this.selectedUnits.clear();this.units=[];this.quantity=1;this.error='';if(v.mode!=='QUANTITY')this.api.units(v.id).subscribe({next:r=>this.units=r,error:e=>this.error=e.error?.message||'Unable to load available units.'});}
  toggleUnit(id:number,checked:boolean){checked?this.selectedUnits.add(id):this.selectedUnits.delete(id);this.quantity=this.selectedUnits.size;}
  open(event:DataTableActionEvent){if(event.key==='view')this.router.navigate(['/dashboard/inventory/adjustments/view',event.row['id']]);}
  async reverse(){const record=this.record;if(!record||this.loading)return;if(!this.reversalReason.trim()){this.error='Enter a correction reason.';return;}if(!await this.confirm.confirm({type:'warning',title:'Reverse adjustment?',message:`Restore ${record.quantity} unit(s) to available stock? Only proceed if these items are physically available. The original record will remain in history.`,confirmText:'Yes, reverse'}))return;this.loading=true;this.error='';try{this.record=await firstValueFrom(this.api.reverse(record.id,this.reversalReason.trim()));this.toast.success('Adjustment reversed.');}catch(e){this.error=(e as any).error?.message||'Unable to reverse adjustment.';this.toast.error(this.error);}finally{this.loading=false;}}
  async save(){
    const item=this.selected;if(!item||this.loading)return;
    if(!this.reason.trim()||!Number.isInteger(this.quantity)||this.quantity<1||this.quantity>Number(item.available)||this.quantity>1000){this.error='Enter a reason and a valid quantity within available stock (maximum 1000).';return;}
    if(item.mode!=='QUANTITY'&&this.selectedUnits.size!==this.quantity){this.error='Select each unit to adjust.';return;}
    if(!await this.confirm.confirm({type:'warning',title:'Record stock adjustment?',message:`${this.quantity} unit(s) of ${item.name} will be removed from available stock. This record cannot be deleted.`,confirmText:'Yes, record adjustment'}))return;
    this.loading=true;this.error='';try{const result=await firstValueFrom(this.api.create({key:this.requestKey,type:this.adjustmentType,variantId:item.id,quantity:this.quantity,reason:this.reason.trim(),unitIds:item.mode==='QUANTITY'?[]:[...this.selectedUnits]}));this.toast.success('Stock adjustment recorded.');await this.router.navigate(['/dashboard/inventory/adjustments/view',result.id]);}catch(e){this.error=(e as any).error?.message||'Unable to record adjustment.';this.toast.error(this.error);}finally{this.loading=false;}
  }
}
