import { Component, OnDestroy, OnInit, signal, computed } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { ProductService } from '../../../core/services/product.service';
import { AuthService } from '../../../core/auth/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { DialogService } from '../../../core/services/dialog.service';
import { ProductDto } from '../../../core/models/product.models';
import { StatusBadgeComponent } from '../../../shared/components/status-badge/status-badge.component';
import { PaginationComponent } from '../../../shared/components/pagination/pagination.component';

@Component({
  selector: 'app-merchant-product-list',
  standalone: true,
  imports: [CommonModule, RouterModule, FormsModule, StatusBadgeComponent, PaginationComponent],
  template: `
    <div class="merchant-prods-page">
      <div class="page-top">
        <div>
          <h2>My Products Catalog</h2>
          <p>Create, update, activate/deactivate, and manage your inventory listings</p>
        </div>
        <a routerLink="/merchant/products/new" class="btn btn-accent">
          <i class="bi bi-plus-circle me-1"></i> Add New Product
        </a>
      </div>

      <!-- Specialized Merchant Category Banner -->
      <div class="domain-banner" *ngIf="merchantCategoryName()">
        <div class="domain-banner-content">
          <i class="bi bi-shield-check domain-icon"></i>
          <div>
            <strong>Store Category Specialization: {{ merchantCategoryName() }}</strong>
            <p>Your merchant portal displays and manages products assigned exclusively to your authorized domain.</p>
          </div>
        </div>
        <span class="badge badge-success">Category Locked</span>
      </div>

      <form class="catalog-search" (ngSubmit)="loadProducts(0)">
        <label for="catalog-search">Search your products</label>
        <div class="action-btns">
          <input id="catalog-search" name="query" [(ngModel)]="query" class="form-control" placeholder="Product name or description" />
          <button class="btn btn-secondary" type="submit" [disabled]="loading()">Search</button>
          <button class="btn btn-outline" type="button" (click)="query = ''; loadProducts(0)" [disabled]="loading()">Reset</button>
        </div>
      </form>
      <p *ngIf="loading()" role="status">Loading your catalog...</p>
      <div *ngIf="error()" class="alert alert-danger" role="alert">
        {{ error() }} <button class="btn btn-secondary btn-sm" (click)="loadProducts(currentPage())">Retry</button>
      </div>
      <div class="card table-card" *ngIf="!loading() && !error()">
        <div class="table-responsive">
          <table class="table" *ngIf="products().length > 0; else noProds">
            <thead>
              <tr>
                <th>Product Details</th>
                <th>Category</th>
                <th>Price</th>
                <th>Listing Status</th>
                <th>Visibility Toggle</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              <tr *ngFor="let prod of products()">
                <td>
                  <div class="prod-info-cell">
                    <img *ngIf="prod.imageUrl"
                      [src]="prod.imageUrl"
                      [alt]="prod.name"
                      class="thumb"
                    />
                    <div>
                      <strong>{{ prod.name }}</strong>
                      <small>ID: #{{ prod.id }}</small>
                    </div>
                  </div>
                </td>
                <td><span class="badge badge-subtle">{{ prod.categoryName || 'General' }}</span></td>
                <td><strong>&#8377;{{ prod.price | number:'1.2-2' }}</strong></td>
                <td>
                  <app-status-badge [status]="prod.active ? 'ACTIVE' : 'INACTIVE'"></app-status-badge>
                </td>
                <td>
                  <button
                    class="btn btn-sm"
                    [ngClass]="prod.active ? 'btn-secondary' : 'btn-primary'"
                    (click)="toggleStatus(prod)"
                    [disabled]="busyIds().has(prod.id)"
                  >
                    {{ prod.active ? 'Deactivate' : 'Activate' }}
                  </button>
                </td>
                <td>
                  <div class="action-btns">
                    <a [routerLink]="['/merchant/products', prod.id, 'edit']" class="btn btn-outline btn-sm">
                      <i class="bi bi-pencil me-1"></i> Edit
                    </a>
                    <button class="btn btn-danger btn-sm" (click)="deleteProduct(prod.id)" [disabled]="busyIds().has(prod.id)">
                      <i class="bi bi-trash3 me-1"></i> Delete
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>

          <ng-template #noProds>
            <div style="padding: 3.5rem; text-align: center; color: var(--text-muted);">
              <p>No products found in your catalog. Click "Add New Product" to start selling!</p>
            </div>
          </ng-template>
        </div>

        <div style="padding: 1rem; display: flex; justify-content: center;">
          <app-pagination
            [currentPage]="currentPage()"
            [totalPages]="totalPages()"
            (pageChange)="loadProducts($event)"
          ></app-pagination>
        </div>
      </div>
    </div>
  `,
  styles: [`
    .merchant-prods-page { display: flex; flex-direction: column; gap: 1.5rem; }
    .page-top { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 1rem; }
    .page-top h2 { font-size: 1.85rem; font-weight: 800; }
    
    .domain-banner {
      display: flex;
      justify-content: space-between;
      align-items: center;
      background: linear-gradient(135deg, #f0fdf4 0%, #ecfdf5 100%);
      border: 1px solid #a7f3d0;
      border-radius: var(--radius-lg);
      padding: 1rem 1.25rem;
      gap: 1rem;
    }
    .domain-banner-content { display: flex; align-items: center; gap: 0.85rem; }
    .domain-icon { font-size: 1.5rem; color: #059669; }
    .domain-banner-content strong { color: #065f46; font-size: 0.95rem; }
    .domain-banner-content p { margin: 0; font-size: 0.8125rem; color: #047857; }

    .table-card { background: #ffffff; }
    .prod-info-cell { display: flex; align-items: center; gap: 0.75rem; }
    .thumb { width: 48px; height: 48px; object-fit: cover; border-radius: var(--radius-sm); }
    .action-btns { display: flex; gap: 0.5rem; flex-wrap: wrap; }
    .catalog-search input { flex: 1; min-width: 180px; }
  `]
})
export class MerchantProductListComponent implements OnInit, OnDestroy {
  products = signal<ProductDto[]>([]);
  currentPage = signal(0);
  totalPages = signal(0);
  loading = signal(false);
  error = signal('');
  busyIds = signal(new Set<number>());
  query = '';
  private loadSubscription?: Subscription;
  merchantCategoryName = computed(() => this.authService.currentUser()?.assignedCategoryName || '');

  constructor(private productService: ProductService, private authService: AuthService,
    private toast: ToastService, private dialog: DialogService) {}

  ngOnInit(): void { this.loadProducts(0); }
  ngOnDestroy(): void { this.loadSubscription?.unsubscribe(); }

  loadProducts(page: number): void {
    this.loadSubscription?.unsubscribe();
    this.currentPage.set(page);
    this.loading.set(true);
    this.error.set('');
    this.loadSubscription = this.productService.getMerchantProducts(page, 15, undefined, undefined, undefined, this.query).subscribe({
      next: result => {
        if (result.content.length === 0 && page > 0) { this.loadProducts(page - 1); return; }
        this.products.set(result.content);
        this.currentPage.set(result.number);
        this.totalPages.set(result.totalPages);
        this.loading.set(false);
      },
      error: error => {
        this.loading.set(false);
        this.error.set(error?.error?.message || 'Could not load your catalog. Please try again.');
      }
    });
  }

  toggleStatus(product: ProductDto): void {
    if (this.busyIds().has(product.id)) return;
    this.setBusy(product.id, true);
    this.productService.updateProductStatus(product.id, !product.active).subscribe({
      next: updated => {
        this.setBusy(product.id, false);
        this.products.update(products => products.map(item => item.id === product.id ? updated : item));
        this.toast.success(`Product ${updated.active ? 'activated' : 'deactivated'}.`);
      },
      error: error => {
        this.setBusy(product.id, false);
        this.toast.error(error?.error?.message || 'Could not update the listing status. Please try again.');
      }
    });
  }

  async deleteProduct(id: number): Promise<void> {
    if (this.busyIds().has(id)) return;
    const confirmed = await this.dialog.confirm({ title: 'Delete Product Listing?',
      message: 'Permanently delete this product listing? This action cannot be undone.',
      confirmText: 'Delete Permanently', type: 'danger' });
    if (!confirmed || this.busyIds().has(id)) return;
    this.setBusy(id, true);
    this.productService.deleteProduct(id).subscribe({
      next: () => {
        this.setBusy(id, false);
        this.toast.info('Product deleted.');
        this.loadProducts(this.currentPage());
      },
      error: error => {
        this.setBusy(id, false);
        this.toast.error(error?.error?.message || 'Could not delete the product. Please try again.');
      }
    });
  }

  private setBusy(id: number, busy: boolean): void {
    this.busyIds.update(ids => {
      const updated = new Set(ids);
      if (busy) updated.add(id); else updated.delete(id);
      return updated;
    });
  }
}
