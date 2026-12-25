import { NgModule } from '@angular/core';
import { RouterModule, Routes } from '@angular/router';
import { AUTH_ROUTES } from './features/auth/auth.routes';
import { AuthGuard } from './core/guards/auth.guard';
import { RoleGuard } from './core/guards/role.guard';
import { DashboardComponent } from './layouts/dashboard/dashboard-layout.component';
import { DashboardOverviewComponent } from './features/dashboard/pages/dashboard-overview.component';

const routes: Routes = [
  {
    path: 'auth',
    children: AUTH_ROUTES
  },
  {
    path: 'admin',
    loadChildren: () => import('./features/admin/admin.module').then((m) => m.AdminModule),
    canActivate: [AuthGuard, RoleGuard],
    data: { roles: ['SUPER_ADMIN', 'ADMIN'] }
  },
  {
    path: 'dashboard',
    component: DashboardComponent,
    canActivate: [AuthGuard],
    children: [
      { path: '', component: DashboardOverviewComponent, pathMatch: 'full' },
      { path: 'pos', loadComponent: () => import('./features/sales/pos.component').then(m => m.PosComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER','USER'] } },
      { path: 'sales', loadComponent: () => import('./features/sales/orders.component').then(m => m.OrdersComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER','USER'] } },
      { path: 'sales/view/:id', loadComponent: () => import('./features/sales/sale-detail.component').then(m => m.SaleDetailComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER','USER'] } },
      { path: 'profile', loadComponent: () => import('./features/users/pages/profile/user-profile.component').then(m => m.UserProfileComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER','USER'] } },
      { path: 'customers/create', loadComponent: () => import('./features/customers/customer-form.component').then(m => m.CustomerFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'customers/edit/:id', loadComponent: () => import('./features/customers/customer-form.component').then(m => m.CustomerFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'customers/view/:id', loadComponent: () => import('./features/customers/customer-form.component').then(m => m.CustomerFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER','USER'], readOnly: true } },
      { path: 'customers', loadComponent: () => import('./features/customers/customers-list.component').then(m => m.CustomersListComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER','USER'] } },
      { path: 'inventory', loadComponent: () => import('./features/inventory/inventory-dashboard.component').then(m => m.InventoryDashboardComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'inventory/adjustments/create', loadComponent: () => import('./features/inventory/adjustments.component').then(m => m.AdjustmentsComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], page: 'create' } },
      { path: 'inventory/adjustments/view/:id', loadComponent: () => import('./features/inventory/adjustments.component').then(m => m.AdjustmentsComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], page: 'view' } },
      { path: 'inventory/adjustments', loadComponent: () => import('./features/inventory/adjustments.component').then(m => m.AdjustmentsComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], page: 'list' } },
      { path: 'purchase-orders/import', loadComponent: () => import('./features/purchasing/stock-import.component').then(m => m.StockImportComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'stores/create', loadComponent: () => import('./features/purchasing/supplier-store-form.component').then(m => m.SupplierStoreFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'stores/edit/:id', loadComponent: () => import('./features/purchasing/supplier-store-form.component').then(m => m.SupplierStoreFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'stores/view/:id', loadComponent: () => import('./features/purchasing/supplier-store-form.component').then(m => m.SupplierStoreFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], readOnly: true } },
      { path: 'stores', loadComponent: () => import('./features/purchasing/supplier-stores-list.component').then(m => m.SupplierStoresListComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'categories/create', loadComponent: () => import('./features/purchasing/category-form.component').then(m => m.CategoryFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'categories/edit/:id', loadComponent: () => import('./features/purchasing/category-form.component').then(m => m.CategoryFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'categories/view/:id', loadComponent: () => import('./features/purchasing/category-form.component').then(m => m.CategoryFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], readOnly: true } },
      { path: 'categories', loadComponent: () => import('./features/purchasing/categories-list.component').then(m => m.CategoriesListComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'units/create', loadComponent: () => import('./features/purchasing/unit-form.component').then(m => m.UnitFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'units/edit/:id', loadComponent: () => import('./features/purchasing/unit-form.component').then(m => m.UnitFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'units/view/:id', loadComponent: () => import('./features/purchasing/unit-form.component').then(m => m.UnitFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], readOnly: true } },
      { path: 'units', loadComponent: () => import('./features/purchasing/units-list.component').then(m => m.UnitsListComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'] } },
      { path: 'purchase-orders/create', loadComponent: () => import('./features/purchasing/purchase-orders.component').then(m => m.PurchaseOrdersComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], page: 'create' } },
      { path: 'purchase-orders/edit/:id', loadComponent: () => import('./features/purchasing/purchase-orders.component').then(m => m.PurchaseOrdersComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], page: 'edit' } },
      { path: 'purchase-orders/view/:id', loadComponent: () => import('./features/purchasing/purchase-orders.component').then(m => m.PurchaseOrdersComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], page: 'detail' } },
      { path: 'purchase-orders', loadComponent: () => import('./features/purchasing/purchase-orders.component').then(m => m.PurchaseOrdersComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN','MANAGER'], page: 'list' } },
      { path: 'products/create', loadComponent: () => import('./features/products/product-form.component').then(m => m.ProductFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN', 'MANAGER'] } },
      { path: 'products/edit/:id', loadComponent: () => import('./features/products/product-form.component').then(m => m.ProductFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN', 'MANAGER'] } },
      { path: 'products/view/:id', loadComponent: () => import('./features/products/product-form.component').then(m => m.ProductFormComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN', 'MANAGER', 'USER'], readOnly: true } },
      { path: 'products', loadComponent: () => import('./features/products/products-list.component').then(m => m.ProductsListComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN', 'MANAGER', 'USER'] } },
      { path: 'users', loadComponent: () => import('./features/users/pages/users-list/dashboard-users.component').then((m) => m.DashboardUsersComponent), canActivate: [RoleGuard], data: { roles: ['ADMIN'] } },
      { path: 'tenants/create', loadComponent: () => import('./features/tenants/pages/tenant-form.component').then((m) => m.TenantFormComponent), canActivate: [RoleGuard], data: { roles: ['SUPER_ADMIN'] } },
      { path: 'tenants/edit/:id', loadComponent: () => import('./features/tenants/pages/tenant-form.component').then((m) => m.TenantFormComponent), canActivate: [RoleGuard], data: { roles: ['SUPER_ADMIN'] } },
      { path: 'tenants/view/:id', loadComponent: () => import('./features/tenants/pages/tenant-form.component').then((m) => m.TenantFormComponent), canActivate: [RoleGuard], data: { roles: ['SUPER_ADMIN'], readOnly: true } },
      { path: 'tenants', pathMatch: 'full', loadComponent: () => import('./features/tenants/pages/tenants-list.component').then((m) => m.DashboardTenantsComponent), canActivate: [RoleGuard], data: { roles: ['SUPER_ADMIN'] } }
    ]
  },

  {
    path: 'upcoming/:feature',
    loadComponent: () => import('./features/upcoming/pages/upcoming/upcoming.component').then((m) => m.UpcomingComponent),
    canActivate: [AuthGuard]
  },
  { path: '', redirectTo: 'auth/login', pathMatch: 'full' },
  { path: '**', redirectTo: 'auth/login' }
];

@NgModule({
  imports: [RouterModule.forRoot(routes)],
  exports: [RouterModule]
})
export class AppRoutingModule {}

