import { Component, OnDestroy, OnInit } from '@angular/core';
import { Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { AuthService } from '../../core/services/auth.service';
import { DataTableAction, DataTableActionEvent, DataTableComponent } from '../../shared/components/data-table/data-table.component';
import { ConfirmationDialogService } from '../../shared/components/confirmation-dialog/confirmation-dialog.service';
import { ProductsService } from './products.service';

@Component({
  standalone: true, imports: [DataTableComponent],
  styleUrl: '../tenants/pages/tenants-list.component.scss',
  template: `
    <main class="tenants-page"><header><h1>Products</h1></header>
      <app-data-table entityName="products" createButtonText="Create Product"
        [columns]="columns" [actions]="actions" [rows]="rows" [loading]="loading" [error]="error"
        [showCreate]="canManage" [page]="page" [pageSize]="size" [totalElements]="total"
        [totalPages]="pages" [first]="page === 0" [last]="page + 1 >= pages" [searchValue]="search"
        (create)="router.navigate(['/dashboard/products/create'])" (refresh)="load()"
        (action)="act($event)" (pageChange)="page=$event; load()"
        (pageSizeChange)="size=$event; page=0; load()" (searchChange)="search=$event; page=0; load()" />
    </main>`
})
export class ProductsListComponent implements OnInit, OnDestroy {
  columns = [{key:'name',label:'Product'}, {key:'category',label:'Category'}, {key:'brand',label:'Brand'},
    {key:'model',label:'Model'}, {key:'sku',label:'SKU'}, {key:'available',label:'Available stock'}, {key:'cashPrice',label:'Price (PKR)'}];
  actions: DataTableAction[] = [{key:'view',label:'View',icon:'visibility'}];
  canManage: boolean;
  rows: Record<string, unknown>[] = [];
  total = 0;
  page = 0;
  size = 10;
  search = '';
  error: string | null = null;
  loading = false;
  private request?: Subscription;
  get pages() { return Math.ceil(this.total / this.size); }

  constructor(private api: ProductsService, public router: Router, auth: AuthService,
              private dialog: ConfirmationDialogService) {
    this.canManage = auth.hasRole('ADMIN') || auth.hasRole('MANAGER');
    if (this.canManage) this.actions.push({key:'edit',label:'Edit',icon:'edit'},
      {key:'archive',label:'Archive',icon:'archive',danger:true});
  }
  ngOnInit() { this.load(); }
  ngOnDestroy() { this.request?.unsubscribe(); }

  load() {
    this.request?.unsubscribe();
    this.loading = true;
    this.error = null;
    this.request = this.api.list(this.page, this.size, this.search).subscribe({
      next: result => { this.rows = result.rows; this.total = result.total; this.loading = false; },
      error: () => { this.error = 'Unable to load products.'; this.loading = false; }
    });
  }

  async act(event: DataTableActionEvent) {
    const id = Number(event.row['id']);
    if (event.key !== 'archive') {
      await this.router.navigate(['/dashboard/products', event.key, id]);
      return;
    }
    if (await this.dialog.confirm({title:'Archive product?', message:String(event.row['name']), confirmText:'Archive'})) {
      this.api.archive(id).subscribe({
        next: () => { if (this.rows.length === 1 && this.page > 0) this.page--; this.load(); },
        error: () => { this.error = 'Unable to archive product.'; }
      });
    }
  }
}
