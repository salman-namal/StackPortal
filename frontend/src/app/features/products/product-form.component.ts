import { CommonModule } from '@angular/common';
import { Component } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import JsBarcode from 'jsbarcode';
import { Product, ProductsService } from './products.service';

@Component({
  standalone: true, imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './product-form.component.html', styleUrl: '../tenants/pages/tenant-form.component.scss'
})
export class ProductFormComponent {
  product: Product = {variants:[], name:'', brand:'', model:'', categoryId:null, extraCategories:[], cashPrice:null, photo:null};
  categories: {id:number; name:string}[] = [];
  readOnly: boolean;
  loading = false;
  saving = false;
  readingPhoto = false;
  error = '';
  get title() { return this.readOnly ? 'View Product' : this.product.id ? 'Edit Product' : 'Create Product'; }

  constructor(private api: ProductsService, route: ActivatedRoute, private router: Router) {
    this.readOnly = !!route.snapshot.data['readOnly'];
    this.api.categories().subscribe({next: rows => this.categories = rows, error: () => this.error = 'Unable to load categories.'});
    const id = route.snapshot.paramMap.get('id');
    if (id) {
      this.loading = true;
      this.api.get(Number(id)).subscribe({
        next: row => { this.product = row; this.loading = false; },
        error: () => { this.error = 'Unable to open this product.'; }
      });
    }
  }

  changeCategory() {
    this.product.extraCategories = this.product.extraCategories.filter(id => id !== this.product.categoryId);
  }

  async photoChanged(event: Event) {
    const file = (event.target as HTMLInputElement).files?.[0];
    if (!file) return;
    if (!['image/png','image/jpeg','image/webp'].includes(file.type) || file.size > 2 * 1024 * 1024) {
      this.error = 'Choose a PNG, JPG or WebP up to 2 MB.';
      return;
    }
    this.readingPhoto = true;
    const reader = new FileReader();
    reader.onload = () => { this.product.photo = String(reader.result); this.error = ''; };
    reader.onerror = () => { this.error = 'Unable to read the photo.'; };
    reader.onloadend = () => { this.readingPhoto = false; };
    reader.readAsDataURL(file);
  }

  save() {
    if (this.readOnly || this.saving || this.readingPhoto) return;
    this.saving = true;
    this.api.save(this.product).subscribe({
      next: row => this.router.navigate(['/dashboard/products/view', row.id]),
      error: err => { this.error = err.error?.message || 'Unable to save product.'; this.saving = false; }
    });
  }

  printLabel(barcode = this.product.barcode, variation = '') {
    if (!barcode) return;
    const popup = window.open('', '_blank', 'width=400,height=350');
    if (!popup) { this.error = 'Allow the print window to open.'; return; }
    popup.opener = null;
    const label = popup.document.createElement('p');
    label.textContent = [this.product.name, variation].filter(Boolean).join(' · ');
    const svg = popup.document.createElementNS('http://www.w3.org/2000/svg','svg');
    popup.document.body.append(label, svg);
    JsBarcode(svg, barcode, {format:'CODE128',height:48});
    popup.print();
  }
}
