import { Component, OnDestroy, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ProductService } from '../../../core/services/product.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { AuthService } from '../../../core/auth/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { ProductDto } from '../../../core/models/product.models';
import { InventoryDto } from '../../../core/models/inventory.models';
import { Subscription } from 'rxjs';
import { PaginationComponent } from '../../../shared/components/pagination/pagination.component';

interface InventoryItemView {
  product: ProductDto;
  availableQuantity: number;
  reservedQuantity: number;
  soldQuantity: number;
  isLoading: boolean;
  error: string;
}

@Component({
  selector: 'app-merchant-inventory',
  standalone: true,
  imports: [CommonModule, FormsModule, PaginationComponent],
  template: `
    <div class="inventory-page">
      <div class="page-top">
        <div>
          <h2>Stock & Inventory Console</h2>
          <p>Real-time distributed stock allocation across available, reserved, and sold inventory</p>
        </div>
      </div>

      <form (ngSubmit)="loadInventory(0)">
        <label for="inventory-search">Search your inventory</label>
        <div class="search-controls">
          <input id="inventory-search" name="query" class="form-control" [(ngModel)]="query" placeholder="Product name or description" />
          <button type="submit" class="btn btn-secondary" [disabled]="loading() || isSaving">Search</button>
          <button type="button" class="btn btn-outline" (click)="query = ''; loadInventory(0)" [disabled]="loading() || isSaving">Reset</button>
          <button type="button" class="btn btn-outline" (click)="loadInventory(currentPage())" [disabled]="loading() || isSaving">Refresh</button>
        </div>
      </form>
      <p *ngIf="loading()" role="status">Loading merchant inventory...</p>
      <div class="alert alert-danger" *ngIf="error()" role="alert">
        {{ error() }} <button class="btn btn-secondary btn-sm" (click)="loadInventory(currentPage())">Retry</button>
      </div>
      <div class="card table-card" *ngIf="!loading() && !error()">
        <div class="table-responsive">
          <table class="table" *ngIf="items().length; else emptyInventory">
            <thead><tr><th>Product</th><th>Category</th><th>Price</th><th>Available Units</th><th>Reserved Units</th><th>Units Sold</th><th>Action</th></tr></thead>
            <tbody>
              <tr *ngFor="let item of items()">
                <td><div class="prod-cell">
                  <img *ngIf="item.product.imageUrl" [src]="item.product.imageUrl" [alt]="item.product.name" class="thumb" />
                  <div><strong>{{ item.product.name }}</strong><small>SKU: PROD-{{ item.product.id }}</small></div>
                </div></td>
                <td>{{ item.product.categoryName }}</td>
                <td>&#8377;{{ item.product.price | number:'1.2-2' }}</td>
                <ng-container *ngIf="!item.isLoading && !item.error; else unavailableStock">
                  <td><span class="badge" [ngClass]="item.availableQuantity > 5 ? 'badge-success' : (item.availableQuantity > 0 ? 'badge-warning' : 'badge-danger')">{{ item.availableQuantity }} in stock</span></td>
                  <td>{{ item.reservedQuantity }} reserved</td><td>{{ item.soldQuantity }} sold</td>
                </ng-container>
                <ng-template #unavailableStock><td colspan="3" [attr.role]="item.error ? 'alert' : 'status'">{{ item.isLoading ? 'Loading stock...' : item.error }}</td></ng-template>
                <td>
                  <button *ngIf="item.error" class="btn btn-secondary btn-sm" (click)="loadItem(item)" [disabled]="isSaving">Retry</button>
                  <button *ngIf="!item.error" class="btn btn-secondary btn-sm" (click)="openUpdateStockModal(item)" [disabled]="item.isLoading || isSaving">Adjust Stock</button>
                </td>
              </tr>
            </tbody>
          </table>
          <ng-template #emptyInventory><p class="empty-inventory">No products found. Add a product to manage its inventory.</p></ng-template>
        </div>
        <app-pagination [currentPage]="currentPage()" [totalPages]="totalPages()" (pageChange)="loadInventory($event)"></app-pagination>
      </div>

      <!-- Quick Adjust Stock Modal -->
      <div class="modal-overlay" *ngIf="selectedItem" (click)="closeModal()">
        <div class="modal-box animate-fade-in" role="dialog" aria-modal="true" aria-labelledby="stock-modal-title" (click)="$event.stopPropagation()">
          <div class="modal-header">
            <h3 id="stock-modal-title">Adjust Stock for {{ selectedItem.product.name }}</h3>
          </div>
          <div class="modal-body">
            <div class="form-group">
              <label class="form-label" for="stock-quantity">New Available Stock Quantity</label>
              <p>Reserved and sold units remain accounted for separately.</p>
              <input
                id="stock-quantity"
                type="number"
                step="1"
                [disabled]="isSaving"
                [(ngModel)]="newStockQuantity"
                min="0"
                class="form-control"
              />
            </div>
          </div>
          <div class="modal-footer">
            <button class="btn btn-secondary" (click)="closeModal()" [disabled]="isSaving">Cancel</button>
            <button class="btn btn-primary" (click)="saveStock()" [disabled]="isSaving || !validStockQuantity">
              {{ isSaving ? 'Saving...' : 'Update Stock' }}
            </button>
          </div>
        </div>
      </div>
    </div>
  `,
  styles: [`
    .inventory-page { display: flex; flex-direction: column; gap: 1.5rem; }
    .search-controls { display: flex; gap: .5rem; flex-wrap: wrap; }
    .search-controls input { flex: 1; min-width: 180px; }
    .empty-inventory { padding: 2rem; text-align: center; }
    .prod-cell small { display: block; }
    .page-top h2 { font-size: 1.85rem; font-weight: 800; }
    .table-card { background: #ffffff; }
    .prod-cell { display: flex; align-items: center; gap: 0.75rem; }
    .thumb { width: 44px; height: 44px; object-fit: cover; border-radius: var(--radius-sm); }

    .modal-overlay {
      position: fixed;
      inset: 0;
      background: rgba(15, 23, 42, 0.6);
      backdrop-filter: blur(4px);
      display: flex;
      align-items: center;
      justify-content: center;
      z-index: 9999;
      padding: 1rem;
    }
    .modal-box {
      background: #ffffff;
      border-radius: var(--radius-xl);
      max-width: 440px;
      width: 100%;
      box-shadow: var(--shadow-xl);
      overflow: hidden;
    }
    .modal-header { padding: 1.5rem 1.5rem 1rem; }
    .modal-body { padding: 0 1.5rem 1.5rem; }
    .modal-footer {
      padding: 1rem 1.5rem;
      background: var(--bg-subtle);
      display: flex;
      justify-content: flex-end;
      gap: 0.5rem;
    }
  `]
})
export class MerchantInventoryComponent implements OnInit, OnDestroy {
  items = signal<InventoryItemView[]>([]);
  loading = signal(false);
  error = signal('');
  currentPage = signal(0);
  totalPages = signal(0);
  selectedItem: InventoryItemView | null = null;
  newStockQuantity: number | null = 0;
  isSaving = false;
  query = '';
  private subscriptions = new Subscription();

  constructor(private productService: ProductService, private inventoryService: InventoryService,
    private authService: AuthService, private toast: ToastService) {}

  ngOnInit(): void { this.loadInventory(); }
  ngOnDestroy(): void { this.subscriptions.unsubscribe(); }

  get validStockQuantity(): boolean {
    return typeof this.newStockQuantity === 'number' && Number.isSafeInteger(this.newStockQuantity)
      && this.newStockQuantity >= 0 && this.newStockQuantity <= 2147483647;
  }

  loadInventory(page = 0): void {
    if (this.isSaving) return;
    this.selectedItem = null;
    this.subscriptions.unsubscribe();
    this.subscriptions = new Subscription();
    this.currentPage.set(page);
    this.loading.set(true);
    this.error.set('');
    this.subscriptions.add(this.productService.getMerchantProducts(page, 15, undefined, undefined, undefined, this.query).subscribe({
      next: result => {
        if (!result.content.length && page > 0 && page >= result.totalPages) {
          this.loadInventory(Math.max(0, result.totalPages - 1));
          return;
        }
        this.currentPage.set(result.number);
        this.totalPages.set(result.totalPages);
        this.items.set(result.content.map(product => ({ product, availableQuantity: 0, reservedQuantity: 0,
          soldQuantity: 0, isLoading: true, error: '' })));
        this.loading.set(false);
        this.items().forEach(item => this.loadItem(item));
      },
      error: error => {
        this.loading.set(false);
        this.error.set(error?.error?.message || 'Could not load your inventory. Please try again.');
      }
    }));
  }

  loadItem(item: InventoryItemView): void {
    this.items.update(items => items.map(row => row.product.id === item.product.id ? { ...row, isLoading: true, error: '' } : row));
    this.subscriptions.add(this.inventoryService.getInventory(item.product.id).subscribe({
      next: inventory => this.updateItem(item.product.id, inventory),
      error: () => this.items.update(items => items.map(row => row.product.id === item.product.id
        ? { ...row, isLoading: false, error: 'Stock unavailable. Retry to load current quantities.' } : row))
    }));
  }

  openUpdateStockModal(item: InventoryItemView): void {
    if (item.isLoading || item.error || this.isSaving) return;
    this.selectedItem = item;
    this.newStockQuantity = item.availableQuantity;
  }
  closeModal(): void { if (!this.isSaving) this.selectedItem = null; }

  saveStock(): void {
    if (!this.selectedItem || this.isSaving) return;
    if (!this.validStockQuantity) { this.toast.error('Enter a whole stock quantity between 0 and 2147483647.'); return; }
    const productId = this.selectedItem.product.id;
    this.isSaving = true;
    this.subscriptions.add(this.inventoryService.updateStock(productId, this.newStockQuantity!).subscribe({
      next: inventory => {
        this.isSaving = false;
        this.updateItem(productId, inventory);
        this.selectedItem = null;
        this.toast.success('Available stock updated successfully.');
      },
      error: error => {
        this.isSaving = false;
        this.toast.error(error?.error?.message || 'Could not update stock. Please try again.');
      }
    }));
  }

  private updateItem(productId: number, inventory: InventoryDto): void {
    this.items.update(items => items.map(item => item.product.id === productId ? { ...item,
      availableQuantity: inventory.availableStock ?? inventory.availableQuantity ?? 0,
      reservedQuantity: inventory.reservedStock ?? inventory.reservedQuantity ?? 0,
      soldQuantity: inventory.soldStock ?? inventory.soldQuantity ?? 0,
      isLoading: false, error: '' } : item));
  }
}
