import { CommonModule } from '@angular/common';
import { Component, OnDestroy, OnInit } from '@angular/core';
import { Router } from '@angular/router';
import { Subject, catchError, debounceTime, distinctUntilChanged, forkJoin, map, of, takeUntil } from 'rxjs';
import { AuthService } from '../../core/services/auth.service';
import { DataTableAction, DataTableActionEvent, DataTableColumn, DataTableComponent, DataTableFilter, DataTableFilterChange, DataTableSortChange } from '../../shared/components/data-table/data-table.component';
import { ConfirmationDialogService } from '../../shared/components/confirmation-dialog/confirmation-dialog.service';
import { ToastService } from '../../core/services/toast.service';
import { ProductsService } from './products.service';

@Component({
  standalone: true, imports: [CommonModule, DataTableComponent],
  styleUrls: ['../tenants/pages/tenants-list.component.scss', './products-list.component.scss'],
  template: `
    <main class="tenants-page products-list-page"><header><div><p>INVENTORY CATALOG</p><h1>Products</h1><span>Manage products, variations, barcodes, and stock availability.</span></div></header>
      <div class="product-layout-switch" role="group" aria-label="Product layout">
        <span>View</span><button type="button" [class.active]="layout === 'list'" (click)="layout = 'list'">List</button><button type="button" [class.active]="layout === 'grid'" (click)="layout = 'grid'">Grid</button>
      </div>
      <app-data-table *ngIf="layout === 'list'" entityName="products" createButtonText="Create Product"
        [columns]="columns" [filters]="filters" [actions]="actions" [rows]="rows" [loading]="loading" [error]="error"
        [showCreate]="canManage" [page]="page" [pageSize]="size" [totalElements]="total"
        [totalPages]="pages" [first]="page === 0" [last]="page + 1 >= pages" [searchValue]="search"
        [sortBy]="sortBy" [sortDir]="sortDir"
        (create)="router.navigate(['/dashboard/products/create'])" (refresh)="load()"
        (action)="act($event)" (pageChange)="page=$event; load()"
        (pageSizeChange)="size=$event; page=0; load()" (searchChange)="onSearchChange($event)"
        (sortChange)="onSortChange($event)" (filterChange)="onFilterChange($event)" />
      <section *ngIf="layout === 'grid'" class="product-grid-card">
        <div class="grid-toolbar"><div class="grid-toolbar-left">
          <label class="grid-search"><span class="material-symbols-outlined">search</span><input [value]="search" (input)="onSearchChange($any($event.target).value)" placeholder="Search products..." aria-label="Search products"></label>
          <button *ngIf="canManage" class="grid-create" type="button" (click)="router.navigate(['/dashboard/products/create'])">+ Create Product</button>
          <button class="grid-refresh" type="button" (click)="load()"><span class="material-symbols-outlined">refresh</span>Refresh</button>
        </div><div class="grid-filters">
          <label>Category <select [value]="filters[0]?.selected ?? ''" (change)="onFilterChange({key: 'categoryId', value: $any($event.target).value})"><option value="">All</option><option *ngFor="let option of categoryOptions" [value]="option.value">{{option.label}}</option></select></label>
          <label>Sort <select [value]="sortBy + ':' + sortDir" (change)="changeGridSort($any($event.target).value)"><option value="id:desc">Newest</option><option value="name:asc">Name: A–Z</option><option value="name:desc">Name: Z–A</option><option value="retailPrice:asc">Price: Low to high</option><option value="retailPrice:desc">Price: High to low</option><option value="available:desc">Stock: High to low</option></select></label>
        </div></div>
        <p *ngIf="error && !loading" class="grid-state error">{{error}}</p><p *ngIf="loading" class="grid-state">Loading products…</p><p *ngIf="!loading && !error && !rows.length" class="grid-state">No products found.</p>
        <div *ngIf="!loading && rows.length" class="product-grid"><button *ngFor="let row of rows; trackBy: trackByRow" type="button" class="product-card" (click)="openProduct(row)">
          <span class="product-card-image"><img [src]="photoFor(row)" [alt]="row['name'] + ''" (error)="usePlaceholder($event)"></span>
          <span class="product-card-copy"><small>{{row['category'] || 'Uncategorized'}}</small><strong>{{row['name']}}</strong><span>{{row['brand'] || '—'}} <i>·</i> {{row['model'] || '—'}}</span></span>
          <span class="product-card-footer"><b>PKR {{priceFor(row)}}</b><em [class.available]="stockFor(row) > 0">{{stockFor(row)}} {{stockFor(row) === 1 ? 'in stock' : 'in stock'}}</em></span>
        </button></div>
        <footer class="grid-pagination"><span>Showing {{rangeStart}}–{{rangeEnd}} of {{total}} products</span><div><select [value]="size" (change)="size = Number($any($event.target).value); page = 0; load()"><option *ngFor="let option of [10, 20, 50]" [value]="option">{{option}} / page</option></select><button type="button" (click)="changePage(page - 1)" [disabled]="page === 0">Previous</button><button *ngFor="let item of pageNumbers" type="button" [class.active]="item === page + 1" (click)="changePage(item - 1)">{{item}}</button><button type="button" (click)="changePage(page + 1)" [disabled]="page + 1 >= pages">Next</button></div></footer>
      </section>
    </main>`
})
export class ProductsListComponent implements OnInit, OnDestroy {
  readonly columns: DataTableColumn[] = [{key:'name',label:'Product',sortable:true,avatar:true}, {key:'category',label:'Primary Category',sortable:true}, {key:'brand',label:'Brand',sortable:true},
    {key:'model',label:'Model',sortable:true}, {key:'sku',label:'SKU'}, {key:'available',label:'Available Stock',sortable:true}, {key:'retailPrice',label:'Price (PKR)',sortable:true}];
  actions: DataTableAction[] = [{key:'view',label:'View',icon:'visibility'}];
  filters: DataTableFilter[] = [];
  canManage: boolean;
  layout: 'list' | 'grid' = 'list';
  rows: Record<string, unknown>[] = [];
  total = 0;
  page = 0;
  size = 10;
  search = '';
  categoryId?: number;
  sortBy = 'id';
  sortDir: 'asc' | 'desc' = 'desc';
  error: string | null = null;
  loading = false;
  private readonly searchChanges = new Subject<string>();
  private readonly destroy$ = new Subject<void>();
  readonly placeholderPhoto = 'data:image/svg+xml,%3Csvg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 240"%3E%3Crect width="320" height="240" fill="%23e2e8f0"/%3E%3Cpath d="M92 177l43-47 34 34 25-27 42 40H92z" fill="%2394a3b8"/%3E%3Ccircle cx="130" cy="92" r="20" fill="%2394a3b8"/%3E%3C/svg%3E';
  get pages() { return Math.ceil(this.total / this.size); }
  get categoryOptions() { return this.filters[0]?.options ?? []; }
  get pageNumbers() { const count = Math.max(1, this.pages); const start = Math.max(1, Math.min(this.page - 1, count - 4)); return Array.from({length: Math.min(count, start + 4) - start + 1}, (_, index) => start + index); }
  get rangeStart() { return this.total ? this.page * this.size + 1 : 0; }
  get rangeEnd() { return Math.min((this.page + 1) * this.size, this.total); }

  constructor(private api: ProductsService, public router: Router, auth: AuthService,
              private dialog: ConfirmationDialogService, private toast: ToastService) {
    this.canManage = auth.hasRole('ADMIN') || auth.hasRole('MANAGER');
    if (this.canManage) this.actions.push({key:'edit',label:'Edit',icon:'edit'},
      {key:'archive',label:'Archive',icon:'archive',danger:true});
  }
  ngOnInit() {
    this.api.categories().pipe(takeUntil(this.destroy$)).subscribe({ next: categories => {
      this.filters = [{ key: 'categoryId', label: 'Category', options: categories.map(category => ({ label: category.name, value: String(category.id) })) }];
    }});
    this.searchChanges.pipe(debounceTime(300), distinctUntilChanged(), takeUntil(this.destroy$)).subscribe(search => { this.search = search; this.page = 0; this.load(); });
    this.load();
  }
  ngOnDestroy() { this.destroy$.next(); this.destroy$.complete(); }

  load() {
    this.loading = true;
    this.error = null;
    this.api.list({page:this.page, size:this.size, search:this.search, categoryId:this.categoryId, sortBy:this.sortBy, sortDir:this.sortDir}).pipe(takeUntil(this.destroy$)).subscribe({
      next: result => {
        this.total = result.total;
        const productRows = result.rows;
        if (!productRows.length) { this.rows = []; this.loading = false; return; }
        forkJoin(productRows.map(row => this.api.get(Number(row['id'])).pipe(
          map(product => ({...row, logoId: product.photos?.[0] || this.placeholderPhoto, photos: product.photos ?? []})),
          catchError(() => of({...row, logoId: this.placeholderPhoto, photos: []}))
        ))).pipe(takeUntil(this.destroy$)).subscribe({ next: rows => { this.rows = rows; this.loading = false; }, error: () => { this.rows = productRows; this.loading = false; } });
      },
      error: () => { this.error = 'Unable to load products.'; this.loading = false; }
    });
  }

  onSearchChange(search: string) { this.searchChanges.next(search.trim()); }
  onSortChange(sort: DataTableSortChange) { this.sortBy = sort.sortBy; this.sortDir = sort.sortDir; this.page = 0; this.load(); }
  onFilterChange(change: DataTableFilterChange) {
    if (change.key === 'categoryId') this.categoryId = change.value ? Number(change.value) : undefined;
    this.filters = this.filters.map(filter => filter.key === change.key ? {...filter, selected: change.value} : filter);
    this.page = 0; this.load();
  }
  changeGridSort(value: string) { const [sortBy, sortDir] = value.split(':'); this.onSortChange({sortBy, sortDir: sortDir as 'asc' | 'desc'}); }
  changePage(nextPage: number) { if (nextPage >= 0 && nextPage < this.pages && nextPage !== this.page) { this.page = nextPage; this.load(); } }
  trackByRow = (_: number, row: Record<string, unknown>) => String(row['id']);
  photoFor(row: Record<string, unknown>) { const photos = row['photos']; return Array.isArray(photos) && photos[0] ? String(photos[0]) : this.placeholderPhoto; }
  usePlaceholder(event: Event) { (event.target as HTMLImageElement).src = this.placeholderPhoto; }
  priceFor(row: Record<string, unknown>) { return new Intl.NumberFormat('en-PK', {minimumFractionDigits: 0, maximumFractionDigits: 2}).format(Number(row['retailPrice'] ?? 0)); }
  stockFor(row: Record<string, unknown>) { return Number(row['available'] ?? 0); }
  openProduct(row: Record<string, unknown>) { this.router.navigate(['/dashboard/products/view', Number(row['id'])]); }

  async act(event: DataTableActionEvent) {
    const id = Number(event.row['id']);
    if (event.key !== 'archive') {
      await this.router.navigate(['/dashboard/products', event.key, id]);
      return;
    }
    if (await this.dialog.confirm({title:'Archive product?', message:String(event.row['name']), confirmText:'Archive'})) {
      this.api.archive(id).subscribe({
        next: () => { this.toast.success('Product archived.'); if (this.rows.length === 1 && this.page > 0) this.page--; this.load(); },
        error: error => { this.error = error.error?.message || 'Unable to archive product.'; }
      });
    }
  }
}
