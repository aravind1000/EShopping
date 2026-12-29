import { Component, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { forkJoin } from 'rxjs';
import { OrderService } from '../../../core/services/order.service';
import { ProductService } from '../../../core/services/product.service';
import { OrderDto } from '../../../core/models/order.models';
import { StatusBadgeComponent } from '../../../shared/components/status-badge/status-badge.component';
import { InvoiceModalComponent } from '../../../shared/components/invoice-modal/invoice-modal.component';

@Component({
  selector: 'app-order-success',
  standalone: true,
  imports: [CommonModule, RouterModule, StatusBadgeComponent, InvoiceModalComponent],
  template: `
    <div class="success-page container">
      <p *ngIf="loadError()" role="alert" class="text-danger">{{ loadError() }} <a routerLink="/account/orders">View your orders</a></p>
      <!-- Multi-Order Success Layout -->
      <div class="multi-orders-wrap animate-fade-in" *ngIf="multipleOrders().length > 1; else singleOrderTpl">
        <div class="success-card card mb-4">
          <div class="confetti-icon"><i class="bi bi-check-circle-fill text-success"></i></div>
          <span class="badge badge-success order-confirmed-badge">{{ multipleOrders().length }} Separate Orders Created</span>
          <h1>Thank you for your purchase!</h1>
          <p class="order-subtext">
            Your requested orders are shown below.
          </p>
        </div>

        <div class="orders-grid-list">
          <div class="card order-item-card" *ngFor="let ord of multipleOrders(); let idx = index">
            <div class="order-item-header">
              <div class="order-meta-left">
                <span class="order-badge-pill">Order #{{ idx + 1 }}</span>
                <strong class="order-num">{{ ord.orderNumber }}</strong>
  
              </div>
              <div class="order-meta-right">
                <app-status-badge [status]="ord.status"></app-status-badge>
              </div>
            </div>

            <!-- Product and Category Details -->
            <div class="order-product-body">
              <div class="product-item-row" *ngFor="let item of ord.items">
                <img
                  [src]="item.productImageUrl || 'https://images.unsplash.com/photo-1523275335684-37898b6baf30?w=120'"
                  [alt]="item.productName"
                  class="prod-thumb-sm"
                />
                <div class="prod-desc">
                  <span class="category-badge badge badge-info">{{ getCategoryForItem(item) }}</span>
                  <h4 class="prod-title">{{ item.productName }}</h4>
                  <span class="prod-pricing">Qty: {{ item.quantity }} × ₹{{ item.unitPrice | number:'1.2-2' }}</span>
                </div>
                <div class="prod-total">
                  <strong>₹{{ (item.totalPrice || (item.quantity * item.unitPrice)) | number:'1.2-2' }}</strong>
                </div>
              </div>
            </div>

            <div class="order-card-footer">
              <div class="order-grand-total">
                <small>Order Total:</small>
                <strong>₹{{ ord.totalAmount | number:'1.2-2' }}</strong>
              </div>
              <button class="btn btn-outline-primary btn-sm" (click)="openInvoiceFor(ord)">
                <i class="bi bi-receipt me-1"></i> View receipt
              </button>
            </div>
          </div>
        </div>

        <div class="actions-footer-bar text-center mt-4">
          <a routerLink="/account/orders" class="btn btn-primary me-2">
            View All My Orders <i class="bi bi-arrow-right ms-1"></i>
          </a>
          <a routerLink="/products" class="btn btn-outline">
            Continue Shopping <i class="bi bi-bag ms-1"></i>
          </a>
        </div>
      </div>

      <!-- Single Order Layout (fallback / single item) -->
      <ng-template #singleOrderTpl>
        <div class="success-card card animate-fade-in" *ngIf="order(); else loadingTpl">
          <div class="confetti-icon"><i class="bi bi-check-circle-fill text-success"></i></div>
          <span class="badge badge-success order-confirmed-badge">{{ order()?.status }}</span>
          <h1>Thank you for your order!</h1>
          <p class="order-subtext">
            Your order details are shown below. You can track delivery from your order history.
          </p>

          <!-- Order Snapshot Details -->
          <div class="order-meta-box">
            <div class="meta-row">
              <span class="meta-label">Order Number</span>
              <strong class="order-num">{{ order()?.orderNumber }}</strong>
            </div>

            <div class="meta-row" *ngIf="getOrderCategory(order())">
              <span class="meta-label">Merchant Category</span>
              <span class="badge badge-info">{{ getOrderCategory(order()) }}</span>
            </div>
            <div class="meta-row">
              <span class="meta-label">Payment Method</span>
              <span>{{ order()?.paymentMethod }}</span>
            </div>
            <div class="meta-row">
              <span class="meta-label">Items Subtotal</span>
              <span>₹{{ getItemsSubtotal(order()) | number:'1.2-2' }}</span>
            </div>
            <div class="meta-row">
              <span class="meta-label">Doorstep Delivery</span>
              <span *ngIf="getDeliveryFee(order()) > 0" class="badge" style="background: #fef3c7; color: #b45309; font-weight: 700;">
                ₹{{ getDeliveryFee(order()) | number:'1.2-2' }} (Order under ₹500)
              </span>
              <span *ngIf="getDeliveryFee(order()) === 0" class="badge badge-success">
                No delivery fee
              </span>
            </div>
            <div class="meta-row">
              <span class="meta-label">Status</span>
              <app-status-badge [status]="order()?.status || ''"></app-status-badge>
            </div>
            <div class="meta-row total-row">
              <span class="meta-label">Grand Total</span>
              <strong class="grand-total">₹{{ order()?.totalAmount | number:'1.2-2' }}</strong>
            </div>
          </div>

          <!-- Ordered Items Summary -->
          <div class="ordered-items-list">
            <h4>Product(s) in this Order ({{ order()?.items?.length }})</h4>
            <div class="ordered-item" *ngFor="let item of order()?.items">
              <div class="item-desc">
                <strong>{{ item.productName }}</strong>
                <small><span class="badge badge-secondary me-1" *ngIf="getCategoryForItem(item)">{{ getCategoryForItem(item) }}</span> {{ item.quantity }} × ₹{{ item.unitPrice | number:'1.2-2' }}</small>
              </div>
              <strong class="item-price">₹{{ item.totalPrice | number:'1.2-2' }}</strong>
            </div>
          </div>

          <!-- Action Buttons -->
          <div class="success-actions">
            <button class="btn btn-primary invoice-action-btn" (click)="openInvoiceFor(order()!)">
              <i class="bi bi-receipt me-1"></i> View / Print receipt
            </button>
            <div class="secondary-actions-row">
              <a routerLink="/account/orders" class="btn btn-secondary">
                View My Orders <i class="bi bi-arrow-right ms-1"></i>
              </a>
              <a routerLink="/products" class="btn btn-outline">
                Continue Shopping <i class="bi bi-bag ms-1"></i>
              </a>
            </div>
          </div>
        </div>
      </ng-template>

      <ng-template #loadingTpl>
        <div class="loading-box">
          <p *ngIf="!loadError()">Loading your order details...</p>
        </div>
      </ng-template>

      <!-- Invoice Viewer Modal -->
      <app-invoice-modal
        *ngIf="showInvoice() && activeInvoiceOrder()"
        [order]="activeInvoiceOrder()"
        (closeEvent)="showInvoice.set(false)"
      ></app-invoice-modal>
    </div>
  `,
  styles: [`
    .success-page {
      padding: 2.5rem 1.25rem 4rem;
      max-width: 640px;
    }
    .success-card {
      padding: 2.25rem 2rem;
      text-align: center;
      background: #ffffff;
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-xl);
      box-shadow: var(--shadow-sm);
    }
    .confetti-icon { font-size: 2.75rem; margin-bottom: 0.35rem; }
    .order-confirmed-badge { margin-bottom: 0.75rem; }
    .success-card h1 {
      font-size: 1.65rem;
      font-weight: 700;
      margin-bottom: 0.35rem;
      color: var(--text-primary);
    }
    .order-subtext {
      color: var(--text-secondary);
      font-size: 0.9rem;
      line-height: 1.5;
      margin-bottom: 1.5rem;
    }

    .order-meta-box {
      background: var(--bg-subtle);
      border-radius: var(--radius-lg);
      padding: 1.1rem 1.25rem;
      margin-bottom: 1.5rem;
      display: flex;
      flex-direction: column;
      gap: 0.65rem;
      text-align: left;
      border: 1px solid var(--border-subtle);
    }
    .meta-row {
      display: flex;
      justify-content: space-between;
      align-items: center;
      font-size: 0.875rem;
    }
    .meta-label { color: var(--text-muted); font-weight: 600; }
    .order-num { font-family: var(--font-mono); color: var(--primary-700); }
    .total-row {
      border-top: 1px solid var(--border-strong);
      padding-top: 0.65rem;
      margin-top: 0.25rem;
    }
    .grand-total { font-size: 1.2rem; color: var(--primary-700); }

    .ordered-items-list {
      text-align: left;
      margin-bottom: 1.75rem;
    }
    .ordered-items-list h4 { font-size: 0.95rem; margin-bottom: 0.6rem; color: var(--text-primary); }
    .ordered-item {
      display: flex;
      justify-content: space-between;
      padding: 0.6rem 0;
      border-bottom: 1px solid var(--border-subtle);
    }
    .item-desc { display: flex; flex-direction: column; }
    .item-desc strong { font-size: 0.875rem; color: var(--text-primary); }
    .item-desc small { color: var(--text-muted); font-size: 0.78rem; }
    .item-price { font-size: 0.875rem; color: var(--text-primary); }

    .success-actions {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 0.75rem;
      margin-top: 0.5rem;
    }
    .invoice-action-btn {
      padding: 0.55rem 1.25rem;
      font-size: 0.875rem;
      font-weight: 600;
      border-radius: var(--radius-md);
    }
    .secondary-actions-row {
      display: flex;
      gap: 0.75rem;
      justify-content: center;
      flex-wrap: wrap;
    }
    .secondary-actions-row .btn {
      padding: 0.5rem 1rem;
      font-size: 0.84rem;
      font-weight: 600;
      border-radius: var(--radius-md);
    }
    .loading-box { text-align: center; padding: 3rem; }

    /* Multi Orders Styles */
    .multi-orders-wrap { max-width: 800px; margin: 0 auto; }
    .orders-grid-list { display: flex; flex-direction: column; gap: 1.25rem; }
    .order-item-card {
      padding: 1.5rem;
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-lg);
      background: #ffffff;
      box-shadow: var(--shadow-sm);
    }
    .order-item-header {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 1rem;
      padding-bottom: 0.75rem;
      border-bottom: 1px solid var(--border-subtle);
      flex-wrap: wrap;
      gap: 0.5rem;
    }
    .order-meta-left { display: flex; align-items: center; gap: 0.6rem; flex-wrap: wrap; }
    .order-badge-pill {
      background: #0f172a;
      color: #ffffff;
      font-size: 0.75rem;
      font-weight: 700;
      padding: 2px 8px;
      border-radius: 4px;
    }
    .tracking-pill {
      background: #e0f2fe;
      color: #0369a1;
      font-family: monospace;
      font-size: 0.8rem;
      font-weight: 700;
      padding: 2px 8px;
      border-radius: 4px;
      border: 1px solid #bae6fd;
    }
    .order-product-body {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      margin-bottom: 1rem;
    }
    .product-item-row {
      display: flex;
      align-items: center;
      gap: 1rem;
    }
    .prod-thumb-sm {
      width: 56px;
      height: 56px;
      object-fit: cover;
      border-radius: var(--radius-md);
      border: 1px solid var(--border-subtle);
    }
    .prod-desc { flex: 1; }
    .category-badge {
      font-size: 0.7rem;
      margin-bottom: 0.2rem;
      display: inline-block;
    }
    .prod-title {
      font-size: 0.95rem;
      font-weight: 700;
      color: var(--text-primary);
      margin: 0;
    }
    .prod-pricing {
      font-size: 0.8rem;
      color: var(--text-muted);
    }
    .prod-total { font-size: 1rem; color: var(--text-primary); }
    .order-card-footer {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding-top: 0.75rem;
      border-top: 1px solid var(--border-subtle);
      flex-wrap: wrap;
      gap: 0.5rem;
    }
    .order-grand-total small { display: block; color: var(--text-muted); font-size: 0.75rem; }
    .order-grand-total strong { font-size: 1.15rem; color: var(--primary-700); }
  `]
})
export class OrderSuccessComponent implements OnInit {
  order = signal<OrderDto | null>(null);
  loadError = signal('');
  multipleOrders = signal<OrderDto[]>([]);
  activeInvoiceOrder = signal<OrderDto | null>(null);
  showInvoice = signal<boolean>(false);

  constructor(
    private route: ActivatedRoute,
    private orderService: OrderService,
    private productService: ProductService
  ) {}

  ngOnInit(): void {
    const orderId = +this.route.snapshot.params['orderId'];
    const qOrderIds = this.route.snapshot.queryParams['orderIds'];

    if (qOrderIds) {
      const ids: number[] = qOrderIds.split(',').map((id: string) => +id).filter((id: number) => !isNaN(id) && id > 0);
      if (ids.length > 1) {
        forkJoin(ids.map(id => this.orderService.getOrderById(id))).subscribe({
          next: (orders) => {
            this.multipleOrders.set(orders);
            if (orders.length > 0) {
              this.order.set(orders[0]);
              this.activeInvoiceOrder.set(orders[0]);
            }
          },
          error: () => {
            if (orderId) this.loadSingleOrder(orderId);
          }
        });
        return;
      }
    }

    if (orderId > 0) this.loadSingleOrder(orderId);
    else this.loadError.set('Invalid order link. Please open your order history.');
  }

  private loadSingleOrder(orderId: number): void {
    this.orderService.getOrderById(orderId).subscribe({
      next: (res) => {
        this.order.set(res);
        this.activeInvoiceOrder.set(res);
      },
      error: error => this.loadError.set(error?.error?.message || 'Unable to load this order. Please open your order history.')
    });
  }

  padId(id?: number): string {
    return String(id || 0).padStart(6, '0');
  }

  openInvoiceFor(ord: OrderDto): void {
    this.activeInvoiceOrder.set(ord);
    this.showInvoice.set(true);
  }

  getCategoryForItem(item: any): string {
    if (item.categoryName) return item.categoryName;
    const prod = this.productService.getProductByIdSync(Number(item.productId));
    return prod?.categoryName || 'General';
  }

  getOrderCategory(order: OrderDto | null): string {
    if (!order || !order.items || !order.items.length) return '';
    return this.getCategoryForItem(order.items[0]);
  }

  getItemsSubtotal(order: OrderDto | null): number {
    if (!order || !order.items || order.items.length === 0) return 0;
    const sum = order.items.reduce((s, i) => s + (i.totalPrice || (i.quantity * i.unitPrice)), 0);
    return +sum.toFixed(2);
  }

  getDeliveryFee(order: OrderDto | null): number {
    const subtotal = this.getItemsSubtotal(order);
    return order ? Math.max(0, Number((order.totalAmount - subtotal).toFixed(2))) : 0;
  }
}
