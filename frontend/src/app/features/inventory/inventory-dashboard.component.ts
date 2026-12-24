import {CommonModule} from '@angular/common';
import {Component,OnInit} from '@angular/core';
import {RouterLink} from '@angular/router';
import {InventoryDashboard,InventoryService} from './inventory.service';

@Component({standalone:true,imports:[CommonModule,RouterLink],templateUrl:'./inventory-dashboard.component.html',styleUrl:'./inventory.component.scss'})
export class InventoryDashboardComponent implements OnInit {
  data?:InventoryDashboard;loading=false;error='';
  constructor(private api:InventoryService){}
  ngOnInit(){this.load();}
  load(){this.loading=true;this.error='';this.api.dashboard().subscribe({next:r=>{this.data=r;this.loading=false;},error:e=>{this.error=e.error?.message||'Unable to load inventory dashboard.';this.loading=false;}});}
  label(type:string){return type.replaceAll('_',' ');}
}
