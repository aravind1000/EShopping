import { Component, ElementRef, OnInit, ViewChild, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { OrderService } from '../../../core/services/order.service';
import { DialogService } from '../../../core/services/dialog.service';
import { ToastService } from '../../../core/services/toast.service';
import { OrderDto } from '../../../core/models/order.models';
import { StatusBadgeComponent } from '../../../shared/components/status-badge/status-badge.component';
import { PaginationComponent } from '../../../shared/components/pagination/pagination.component';
import { EmptyStateComponent } from '../../../shared/components/empty-state/empty-state.component';
import { InvoiceModalComponent } from '../../../shared/components/invoice-modal/invoice-modal.component';
import { ReturnSummaryComponent } from '../../../shared/components/return-summary/return-summary.component';
import { finalize } from 'rxjs';

@Component({
  selector: 'app-orders', standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, StatusBadgeComponent, PaginationComponent, EmptyStateComponent, InvoiceModalComponent, ReturnSummaryComponent],
  template: `
    <section class="container orders-page">
      <div class="page-heading"><div><h1>My orders</h1><p>Track deliveries and manage your orders and returns.</p></div><button class="btn btn-secondary btn-sm" [disabled]="isLoading() || cancellingId() !== null || returning()" (click)="loadOrders(currentPage())">Refresh orders</button></div>
      <p *ngIf="isLoading()" role="status">Loading orders...</p>
      <p *ngIf="loadError()" role="alert" class="text-danger">{{ loadError() }} <button class="btn btn-secondary btn-sm" (click)="loadOrders(currentPage())">Retry</button></p>
      <ng-container *ngIf="!isLoading() && !loadError()">
        <article class="card order-card" *ngFor="let order of orders()">
          <header><div><strong>Order #{{ order.orderNumber }}</strong><p>{{ order.createdAt | date:'medium' }}</p></div><app-status-badge [status]="order.status"></app-status-badge></header>
          <div class="order-item" *ngFor="let item of order.items">
            <img *ngIf="item.productImageUrl" [src]="item.productImageUrl" [alt]="item.productName" />
            <div><a [routerLink]="['/products', item.productId]">{{ item.productName }}</a><p>Quantity: {{ item.quantity }} × {{ item.unitPrice | currency:'INR' }}</p></div>
            <strong>{{ item.totalPrice | currency:'INR' }}</strong>
          </div>
          <p>Delivery address: {{ order.shippingAddressSnapshot || 'Address unavailable' }}</p>
          <p>Payment: {{ order.paymentMethod }} · Total: <strong>{{ order.totalAmount | currency:'INR' }}</strong></p>
          <p *ngIf="order.status === 'DELIVERED' && !order.returnRequest" class="text-success">Delivered. You can review your purchased products on their product pages.</p>
          <p *ngIf="order.returnEligible && order.returnWindowEndsAt">Return the full order by {{ order.returnWindowEndsAt | date:'medium' }}. Approved returns are refunded to your wallet after merchant receipt.</p>
          <p *ngIf="order.status === 'DELIVERED' && !order.returnRequest && !order.returnEligible">Online returns are unavailable for this order.</p>
          <app-return-summary *ngIf="order.returnRequest as request" [request]="request"></app-return-summary>
          <div class="order-actions">
            <button class="btn btn-outline btn-sm" (click)="openInvoice(order)">Order receipt</button>
            <a *ngIf="order.status !== 'CANCELLED'" class="btn btn-secondary btn-sm" routerLink="/track-delivery" [queryParams]="{ orderId: order.id }">Track delivery</a>
            <button *ngIf="canCancelOrder(order.status)" class="btn btn-danger btn-sm" [disabled]="cancellingId() !== null" (click)="cancelOrder(order.id)">{{ cancellingId() === order.id ? 'Cancelling...' : 'Cancel order' }}</button>
            <button *ngIf="order.returnEligible && !order.returnRequest" class="btn btn-outline btn-sm" [disabled]="returning()" (click)="openReturn(order)">Request return</button>
          </div>
        </article>
        <app-empty-state *ngIf="!orders().length" icon="bi-box-seam" title="No orders yet" message="Your orders will appear here after checkout." actionLabel="Start shopping" actionRoute="/products"></app-empty-state>
        <app-pagination [currentPage]="currentPage()" [totalPages]="totalPages()" (pageChange)="loadOrders($event)"></app-pagination>
      </ng-container>
      <app-invoice-modal *ngIf="selectedInvoiceOrder()" [order]="selectedInvoiceOrder()" (closeEvent)="selectedInvoiceOrder.set(null)"></app-invoice-modal>
      <dialog #returnDialog class="return-dialog" aria-labelledby="return-title" aria-describedby="return-description" (cancel)="onReturnCancel($event)" (close)="selectedReturnOrder.set(null)">
        <form *ngIf="selectedReturnOrder() as order" (ngSubmit)="submitReturn()">
          <h2 id="return-title">Return order #{{ order.orderNumber }}</h2>
          <p id="return-description">This request covers all {{ order.items.length }} product lines in this order. After approval, a courier collects the items from your delivery address. Refunds are credited to your wallet after merchant receipt.</p>
          <label for="return-reason">Reason for return</label>
          <textarea id="return-reason" name="reason" [(ngModel)]="returnReason" required minlength="10" maxlength="1000" rows="3" [disabled]="returning()" aria-describedby="reason-help" autofocus></textarea>
          <small id="reason-help">Please describe the issue in 10–1,000 characters.</small>
          <label for="return-remarks">Additional details (optional)</label>
          <textarea id="return-remarks" name="remarks" [(ngModel)]="returnRemarks" maxlength="1000" rows="2" [disabled]="returning()"></textarea>
          <p *ngIf="returnError()" role="alert" class="text-danger">{{ returnError() }}</p>
          <div class="order-actions"><button type="button" class="btn btn-secondary" (click)="closeReturn()" [disabled]="returning()">Cancel</button><button type="submit" class="btn btn-primary" [disabled]="returning() || returnReason.trim().length < 10 || returnRemarks.length > 1000">{{ returning() ? 'Submitting...' : 'Submit return request' }}</button></div>
        </form>
      </dialog>
    </section>
  `,
  styles: [`.orders-page{padding:2rem 1rem 4rem;max-width:980px}.page-heading{display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap}.order-card{padding:1.5rem;margin:1rem 0}header,.order-item{display:flex;align-items:center;justify-content:space-between;gap:1rem}.order-item{border-top:1px solid var(--border-subtle);padding:1rem 0}.order-item div{flex:1}.order-item img{height:56px;width:56px;object-fit:cover;border-radius:8px}.order-actions{display:flex;flex-wrap:wrap;gap:.75rem;margin-top:1rem}p{margin:.5rem 0;color:var(--text-secondary)}.return-dialog{width:min(95vw,580px);max-height:90vh;overflow:auto;border:1px solid var(--border-subtle);border-radius:14px;padding:1.5rem;background:var(--bg-primary,#fff);color:var(--text-primary,#0f172a)}.return-dialog::backdrop{background:#0f172a99}.return-dialog form{display:flex;flex-direction:column;gap:.75rem}.return-dialog h2{margin:0}.return-dialog label{font-weight:600}.return-dialog textarea{width:100%;border:1px solid var(--border-subtle,#cbd5e1);border-radius:8px;padding:.75rem;background:var(--bg-primary,#fff);color:inherit;font:inherit;resize:vertical}small{color:var(--text-secondary)}@media(max-width:600px){.order-card{padding:1rem}.order-item{gap:.6rem;flex-wrap:wrap}.order-item strong{margin-left:auto}.order-actions .btn{flex:1}}`]
})
export class OrdersComponent implements OnInit {
  orders = signal<OrderDto[]>([]);
  currentPage = signal(0);
  totalPages = signal(0);
  isLoading = signal(true);
  loadError = signal('');
  cancellingId = signal<number | null>(null);
  selectedInvoiceOrder = signal<OrderDto | null>(null);
  selectedReturnOrder = signal<OrderDto | null>(null);
  returning = signal(false);
  returnError = signal('');
  returnReason = '';
  returnRemarks = '';
  @ViewChild('returnDialog', { static: true }) returnDialog!: ElementRef<HTMLDialogElement>;
  private loadVersion = 0;
  constructor(private orderService: OrderService, private dialog: DialogService, private toast: ToastService) {}
  ngOnInit(): void { this.loadOrders(0); }
  loadOrders(page: number): void {
    const version = ++this.loadVersion;
    this.isLoading.set(true); this.loadError.set('');
    this.orderService.getMyOrders(page, 10).subscribe({
      next: result => { if (version !== this.loadVersion) return; this.orders.set(result.content); this.currentPage.set(result.number); this.totalPages.set(result.totalPages); this.isLoading.set(false); },
      error: error => { if (version !== this.loadVersion) return; this.loadError.set(error?.error?.message || 'Unable to load orders. Please retry.'); this.isLoading.set(false); }
    });
  }
  openInvoice(order: OrderDto): void { this.selectedInvoiceOrder.set(order); }
  canCancelOrder(status: string): boolean { return ['PENDING', 'CONFIRMED', 'PROCESSING', 'READY_FOR_PICKUP', 'FAILED'].includes(status); }
  openReturn(order: OrderDto): void {
    if (!order.returnEligible || order.returnRequest || this.returning()) return;
    this.returnReason = ''; this.returnRemarks = ''; this.returnError.set(''); this.selectedReturnOrder.set(order);
    this.returnDialog.nativeElement.showModal();
    setTimeout(() => this.returnDialog.nativeElement.querySelector<HTMLElement>('textarea')?.focus());
  }
  closeReturn(): void { if (!this.returning()) this.returnDialog.nativeElement.close(); }
  onReturnCancel(event: Event): void { if (this.returning()) event.preventDefault(); }
  submitReturn(): void {
    const order = this.selectedReturnOrder(), reason = this.returnReason.trim();
    if (!order || this.returning() || reason.length < 10 || reason.length > 1000 || this.returnRemarks.length > 1000) return;
    this.returning.set(true); this.returnError.set('');
    this.orderService.requestOrderReturn(order.id, reason, this.returnRemarks.trim() || undefined).pipe(finalize(() => this.returning.set(false))).subscribe({
      next: updated => { this.orders.update(orders => orders.map(value => value.id === updated.id ? updated : value)); this.toast.success('Return request submitted for review.'); this.returnDialog.nativeElement.close(); },
      error: error => this.returnError.set(error?.error?.message || 'Unable to submit your return. Please retry.')
    });
  }
  async cancelOrder(orderId: number): Promise<void> {
    if (this.cancellingId() !== null) return;
    this.cancellingId.set(orderId);
    const confirmed = await this.dialog.confirm({ title: 'Cancel order?', message: 'Cancel this order? Any wallet payment will be refunded by the server.', confirmText: 'Cancel order', type: 'danger' });
    if (!confirmed) { this.cancellingId.set(null); return; }
    this.orderService.cancelOrder(orderId, 'Customer requested cancellation').subscribe({
      next: updated => { this.orders.update(orders => orders.map(order => order.id === orderId ? updated : order)); this.cancellingId.set(null); },
      error: () => this.cancellingId.set(null)
    });
  }
}
