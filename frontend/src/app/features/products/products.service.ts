import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { appConfig } from '../../core/config/app-config';

export interface Variation { id?: number; label: string; cashPrice: number | null; barcode?: string; }

export interface Product {
  variants: Variation[];
  id?: number;
  version?: number;
  name: string;
  brand: string;
  model: string;
  categoryId: number | null;
  extraCategories: number[];
  cashPrice: number | null;
  photo: string | null;
  barcode?: string;
  sku?: string;
}

@Injectable({providedIn: 'root'})
export class ProductsService {
  private url = appConfig.apiBaseUrl + '/products';
  constructor(private http: HttpClient) {}

  list(page: number, size: number, search: string) {
    return this.http.get<{total: number; rows: Record<string, unknown>[] }>(this.url, {params: {page, size, search}});
  }
  categories() { return this.http.get<{id: number; name: string}[]>(this.url + '/categories'); }
  get(id: number) { return this.http.get<Product>(this.url + '/' + id); }
  save(product: Product) {
    return product.id ? this.http.put<Product>(this.url + '/' + product.id, product)
                      : this.http.post<Product>(this.url, product);
  }
  archive(id: number) { return this.http.delete<void>(this.url + '/' + id); }
}
