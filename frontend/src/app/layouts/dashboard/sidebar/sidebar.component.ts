import { Component, EventEmitter, Input, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { DashboardIconComponent } from '../../../shared/components/dashboard-icon/dashboard-icon.component';
import { StackPortalLogoComponent } from '../../../shared/components/stack-portal-logo/stack-portal-logo.component';
import { AuthService } from '../../../core/services/auth.service';

interface NavigationItem { label: string; icon: 'dashboard' | 'folder' | 'check-square' | 'users' | 'file-chart' | 'bar-chart' | 'calendar' | 'message' | 'settings'; route?: string; superAdminOnly?: boolean; adminOnly?: boolean; tenantOnly?: boolean; purchasingOnly?: boolean; comingSoon?: boolean; }

@Component({ selector: 'app-dashboard-sidebar', standalone: true, imports: [CommonModule, RouterModule, DashboardIconComponent, StackPortalLogoComponent], templateUrl: './sidebar.component.html', styleUrl: './sidebar.component.scss' })
export class SidebarComponent {
  constructor(private readonly auth: AuthService) {}
  @Input() open = false;
  @Input() collapsed = false;
  @Input() userName = 'User';
  @Output() close = new EventEmitter<void>();
  @Output() collapse = new EventEmitter<void>();
  @Output() logout = new EventEmitter<void>();
  readonly inventoryLinks: NavigationItem[] = [
    { label: 'Inventory Dashboard', icon: 'dashboard', route: '/dashboard/inventory', purchasingOnly: true },
    { label: 'Stock Adjustments', icon: 'folder', route: '/dashboard/inventory/adjustments', purchasingOnly: true },
    { label: 'Categories', icon: 'folder', route: '/dashboard/categories', purchasingOnly: true },
    { label: 'Units', icon: 'folder', route: '/dashboard/units', purchasingOnly: true },
    { label: 'Products', icon: 'folder', route: '/dashboard/products', tenantOnly: true },
    { label: 'Supplier Stores', icon: 'folder', route: '/dashboard/stores', purchasingOnly: true },
    { label: 'Purchase Orders', icon: 'folder', route: '/dashboard/purchase-orders', purchasingOnly: true },
  ];
  get visibleInventory(): NavigationItem[] { return this.inventoryLinks.filter(link => this.canSee(link)); }
  readonly workspaceLinks: NavigationItem[] = [
    { label: 'Dashboard', icon: 'dashboard', route: '/dashboard' },
  ];
  readonly operationsLinks: NavigationItem[] = [
    { label: 'Sales / POS', icon: 'check-square', tenantOnly: true, route: '/dashboard/pos' },
    { label: 'Customers', icon: 'users', tenantOnly: true, route: '/dashboard/customers' },
    { label: 'Installments & Recovery', icon: 'calendar', tenantOnly: true, comingSoon: true },
    { label: 'Accounts / Cashbook', icon: 'bar-chart', tenantOnly: true, comingSoon: true },
    { label: 'Reports', icon: 'file-chart', tenantOnly: true, comingSoon: true },
  ];
  readonly administrationLinks: NavigationItem[] = [
    { label: 'Users', icon: 'users', route: '/dashboard/users', adminOnly: true },
    { label: 'Roles & Permissions', icon: 'settings', comingSoon: true, adminOnly: true },
  ];
  readonly tenantManagement: NavigationItem = { label: 'Tenant Management', icon: 'settings', route: '/dashboard/tenants', superAdminOnly: true };
  get visibleWorkspace(): NavigationItem[] { return this.workspaceLinks.filter(link => this.canSee(link)); }
  get visibleOperations(): NavigationItem[] { return this.operationsLinks.filter(link => this.canSee(link)); }
  get visibleAdministration(): NavigationItem[] { return this.administrationLinks.filter(link => this.canSee(link)); }
  get isTenantUser(): boolean { return ['ADMIN', 'MANAGER', 'USER'].some(role => this.auth.hasRole(role)); }
  canSee(link: NavigationItem): boolean { return (!link.purchasingOnly || this.auth.hasRole('ADMIN') || this.auth.hasRole('MANAGER')) && (!link.adminOnly || this.auth.hasRole('ADMIN')) && (!link.superAdminOnly || this.auth.hasRole('SUPER_ADMIN')) && (!link.tenantOnly || ['ADMIN', 'MANAGER', 'USER'].some(role => this.auth.hasRole(role))); }
}
