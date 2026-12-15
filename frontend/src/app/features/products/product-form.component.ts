import {CommonModule} from '@angular/common';
import {Component} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {Product, ProductsService, Variation} from './products.service';

@Component({
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './product-form.component.html',
  styleUrls: ['../tenants/pages/tenant-form.component.scss', './product-form.component.scss']
})
export class ProductFormComponent {
  product: Product = {name: '', shortName: '', brand: '', model: '', description: '', categoryId: null, photos: [], variations: []};
  categories: {id: number; name: string}[] = [];
  units: {id: number; name: string; shortCode: string}[] = [];
  readOnly: boolean;
  loading = false;
  saving = false;
  error = '';
  galleryIndex = 0;

  get title() { return this.readOnly ? 'Product Details' : this.product.id ? 'Edit Product' : 'Create Product'; }
  get selectedCategory() { return this.categories.find(category => category.id === this.product.categoryId)?.name ?? ''; }
  get isPhoneCategory() { return /phone|mobile/i.test(this.selectedCategory); }
  get coverPhoto() { return this.product.photos[0]; }
  get galleryPhoto() { return this.product.photos[this.galleryIndex]; }

  constructor(private api: ProductsService, route: ActivatedRoute, private router: Router) {
    this.readOnly = !!route.snapshot.data['readOnly'];
    this.api.categories().subscribe({next: r => this.categories = r, error: () => this.error = 'Unable to load categories.'});
    this.api.units().subscribe({next: r => { this.units = r; if (!this.product.variations.length) this.addVariation(); }, error: () => this.error = 'Unable to load units.'});
    const id = Number(route.snapshot.paramMap.get('id'));
    if (id) {
      this.loading = true;
      this.api.get(id).subscribe({
        next: r => { this.product = r; this.product.variations.forEach(v => this.splitPhoneCapacity(v)); this.loading = false; },
        error: e => { this.error = e.error?.message || 'Unable to load product.'; this.loading = false; }
      });
    }
  }

  addVariation() {
    this.product.variations.push({
      unitId: this.units.find(unit => unit.shortCode === 'pcs')?.id ?? this.units[0]?.id ?? null,
      color: '', sizeCapacity: '', ram: '', storage: '', retailPrice: null, salePrice: null
    });
  }

  removeVariation(index: number) { if (this.product.variations.length > 1) this.product.variations.splice(index, 1); }
  setCover(index: number) { const [photo] = this.product.photos.splice(index, 1); this.product.photos.unshift(photo); this.galleryIndex = 0; }
  previewPhoto(index: number) { this.galleryIndex = index; }
  previousPhoto() { this.galleryIndex = (this.galleryIndex - 1 + this.product.photos.length) % this.product.photos.length; }
  nextPhoto() { this.galleryIndex = (this.galleryIndex + 1) % this.product.photos.length; }
  removePhoto(index: number) { this.product.photos.splice(index, 1); this.galleryIndex = Math.min(this.galleryIndex, Math.max(0, this.product.photos.length - 1)); }

  photoChanged(event: Event) {
    const files = Array.from((event.target as HTMLInputElement).files ?? []);
    if (this.product.photos.length + files.length > 3) { this.error = 'Add up to three photos.'; return; }
    this.error = '';
    files.forEach(file => {
      if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type) || file.size > 2 * 1024 * 1024) {
        this.error = 'Choose PNG, JPG or WebP up to 2 MB.'; return;
      }
      const reader = new FileReader();
      reader.onload = () => this.product.photos.push(String(reader.result));
      reader.readAsDataURL(file);
    });
  }

  save() {
    if (this.readOnly || this.saving) return;
    this.saving = true;
    this.api.save(this.payload()).subscribe({
      next: result => this.router.navigate(['/dashboard/products/view', result.id]),
      error: e => { this.error = e.error?.message || 'Unable to save product.'; this.saving = false; }
    });
  }

  private payload(): Product {
    return {...this.product, variations: this.product.variations.map(variation => ({
      ...variation,
      sizeCapacity: this.isPhoneCategory ? [variation.ram?.trim(), variation.storage?.trim()].filter(Boolean).join(' / ') : variation.sizeCapacity?.trim()
    }))};
  }

  private splitPhoneCapacity(variation: Variation) {
    const [ram = '', storage = ''] = (variation.sizeCapacity ?? '').split(' / ').map(value => value.trim());
    variation.ram = ram;
    variation.storage = storage;
  }
}
