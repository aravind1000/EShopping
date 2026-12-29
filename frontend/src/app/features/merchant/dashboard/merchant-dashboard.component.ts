import { Component, OnDestroy, OnInit, computed, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { EMPTY, Observable, Subject, expand, finalize, reduce, takeUntil } from 'rxjs';
import { ProductService } from '../../../core/services/product.service';
import { WalletService } from '../../../core/services/wallet.service';
import { DeliveryService } from '../../../core/services/delivery.service';
import { OrderService } from '../../../core/services/order.service';
import { ToastService } from '../../../core/services/toast.service';
import { ProductDto } from '../../../core/models/product.models';
import { MerchantWalletDto, SettlementDto, WalletTransactionDto } from '../../../core/models/wallet.models';
import { DeliveryDto } from '../../../core/models/delivery.models';
import { OrderDto, OrderItemDto } from '../../../core/models/order.models';
import { Page } from '../../../core/models/api-response.models';
import { AuthService } from '../../../core/auth/auth.service';
import { StatusBadgeComponent } from '../../../shared/components/status-badge/status-badge.component';
import { ReturnSummaryComponent } from '../../../shared/components/return-summary/return-summary.component';

@Component({
  selector: 'app-merchant-dashboard', standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, StatusBadgeComponent, ReturnSummaryComponent],
  templateUrl: './merchant-dashboard.component.html',
  styleUrl: './merchant-dashboard.component.css'
})
export class MerchantDashboardComponent implements OnInit, OnDestroy {
  readonly pageSize = 10;
  readonly settlementStatuses = ['PENDING', 'AVAILABLE', 'COMPLETED', 'CANCELLED', 'REFUNDED'];
  products = signal<ProductDto[]>([]);
  orders = signal<OrderDto[]>([]);
  merchantWallet = signal<MerchantWalletDto | null>(null);
  merchantDeliveries = signal<DeliveryDto[]>([]);
  settlements = signal<SettlementDto[]>([]);
  transactions = signal<WalletTransactionDto[]>([]);
  productsLoading = signal(false); ordersLoading = signal(false); deliveriesLoading = signal(false);
  walletLoading = signal(false); settlementsLoading = signal(false); transactionsLoading = signal(false);
  productsError = signal(''); ordersError = signal(''); deliveriesError = signal('');
  walletError = signal(''); settlementsError = signal(''); transactionsError = signal('');
  orderQuery = signal(''); orderStatus = signal(''); orderPage = signal(0);
  settlementStatus = signal(''); settlementPage = signal(0); settlementsTotal = signal(0); settlementPageCount = signal(0);
  transactionPage = signal(0); transactionsTotal = signal(0); transactionPageCount = signal(0);
  expandedOrderId = signal<number | null>(null);
  updatingOrderIds = signal<Set<number>>(new Set());
  readonly activeCount = computed(() => this.products().filter(product => product.active).length);
  readonly inactiveCount = computed(() => this.products().filter(product => !product.active).length);
  readonly orderStatuses = computed(() => [...new Set(this.orders().map(order => order.status))].sort());
  readonly filteredOrders = computed(() => {
    const query = this.orderQuery().trim().toLowerCase();
    return this.orders().filter(order => (!this.orderStatus() || order.status === this.orderStatus()) &&
      (!query || [order.orderNumber, String(order.id), order.customerUsername, ...this.getOrderItems(order).map(item => item.productName)].some(value => value?.toLowerCase().includes(query))));
  });
  readonly visibleOrders = computed(() => this.filteredOrders().slice(this.orderPage() * this.pageSize, (this.orderPage() + 1) * this.pageSize));
  readonly orderPageCount = computed(() => Math.max(1, Math.ceil(this.filteredOrders().length / this.pageSize)));
  readonly isLoading = computed(() => this.productsLoading() || this.ordersLoading() || this.deliveriesLoading() || this.walletLoading() || this.settlementsLoading() || this.transactionsLoading() || this.updatingOrderIds().size > 0);
  private readonly destroyed = new Subject<void>();

  constructor(private productService: ProductService, private walletService: WalletService,
    private deliveryService: DeliveryService, private orderService: OrderService,
    private toast: ToastService, public authService: AuthService) {}

  ngOnInit(): void { this.loadDashboardData(); }
  ngOnDestroy(): void { this.destroyed.next(); this.destroyed.complete(); }
  get merchantCategoryName(): string { return this.authService.currentUser()?.assignedCategoryName || ''; }

  private allPages<T>(fetch: (page: number) => Observable<Page<T>>): Observable<T[]> {
    return fetch(0).pipe(
      expand(page => !page.last && page.number + 1 < page.totalPages ? fetch(page.number + 1) : EMPTY),
      reduce((items, page) => [...items, ...page.content], [] as T[]), takeUntil(this.destroyed)
    );
  }
  loadDashboardData(): void {
    this.loadProducts(); this.loadOrders(); this.loadDeliveries(); this.loadWallet(); this.loadSettlements(); this.loadTransactions();
  }
  loadProducts(): void {
    if (this.productsLoading()) return;
    this.productsLoading.set(true); this.productsError.set('');
    this.allPages(page => this.productService.getMerchantProducts(page, 100)).pipe(finalize(() => this.productsLoading.set(false))).subscribe({
      next: products => this.products.set(products), error: error => this.productsError.set(this.errorMessage(error, 'Unable to load product listings.'))
    });
  }
  loadOrders(): void {
    if (this.ordersLoading()) return;
    this.ordersLoading.set(true); this.ordersError.set('');
    this.allPages(page => this.orderService.getMerchantOrders(page, 100)).pipe(finalize(() => this.ordersLoading.set(false))).subscribe({
      next: orders => { this.orders.set(orders); this.orderPage.set(Math.min(this.orderPage(), this.orderPageCount() - 1)); },
      error: error => this.ordersError.set(this.errorMessage(error, 'Unable to load customer orders.'))
    });
  }
  loadDeliveries(): void {
    if (this.deliveriesLoading()) return;
    this.deliveriesLoading.set(true); this.deliveriesError.set('');
    this.allPages(page => this.deliveryService.getMerchantDeliveries(page, 100)).pipe(finalize(() => this.deliveriesLoading.set(false))).subscribe({
      next: deliveries => this.merchantDeliveries.set(deliveries), error: error => this.deliveriesError.set(this.errorMessage(error, 'Unable to load shipment status.'))
    });
  }
  loadWallet(): void {
    if (this.walletLoading()) return;
    this.walletLoading.set(true); this.walletError.set('');
    this.walletService.getMerchantWallet().pipe(takeUntil(this.destroyed), finalize(() => this.walletLoading.set(false))).subscribe({
      next: wallet => this.merchantWallet.set(wallet), error: error => { this.merchantWallet.set(null); this.walletError.set(this.errorMessage(error, 'Unable to load merchant wallet.')); }
    });
  }
  loadSettlements(page = this.settlementPage()): void {
    if (this.settlementsLoading()) return;
    this.settlementsLoading.set(true); this.settlementsError.set('');
    this.walletService.getMerchantSettlements(this.settlementStatus() || undefined, page, this.pageSize).pipe(takeUntil(this.destroyed), finalize(() => this.settlementsLoading.set(false))).subscribe({
      next: result => { this.settlements.set(result.content); this.settlementPage.set(result.number); this.settlementsTotal.set(result.totalElements); this.settlementPageCount.set(result.totalPages); },
      error: error => this.settlementsError.set(this.errorMessage(error, 'Unable to load settlements.'))
    });
  }
  loadTransactions(page = this.transactionPage()): void {
    if (this.transactionsLoading()) return;
    this.transactionsLoading.set(true); this.transactionsError.set('');
    this.walletService.getMerchantTransactions(page, this.pageSize).pipe(takeUntil(this.destroyed), finalize(() => this.transactionsLoading.set(false))).subscribe({
      next: result => { this.transactions.set(result.content); this.transactionPage.set(result.number); this.transactionsTotal.set(result.totalElements); this.transactionPageCount.set(result.totalPages); },
      error: error => this.transactionsError.set(this.errorMessage(error, 'Unable to load wallet transactions.'))
    });
  }
  setOrderQuery(query: string): void { this.orderQuery.set(query); this.orderPage.set(0); }
  setOrderStatus(status: string): void { this.orderStatus.set(status); this.orderPage.set(0); }
  setSettlementStatus(status: string): void { if (this.settlementsLoading()) return; this.settlementStatus.set(status); this.loadSettlements(0); }
  toggleOrderDetails(id: number): void { this.expandedOrderId.update(current => current === id ? null : id); }
  getOrderItems(order: OrderDto): OrderItemDto[] {
    const user = this.authService.currentUser();
    return (order.items || []).filter(item => user?.role === 'ADMIN' || Number(item.merchantId) === Number(user?.id));
  }
  deliveryFor(orderId: number): DeliveryDto | undefined { return this.merchantDeliveries().find(delivery => delivery.orderId === orderId && !delivery.isReturn); }
  canProcess(order: OrderDto): boolean { return order.status === 'CONFIRMED' && !this.hasDispatchedDelivery(order.id); }
  canDispatch(order: OrderDto): boolean { return ['CONFIRMED', 'PROCESSING'].includes(order.status) && !this.hasDispatchedDelivery(order.id); }
  private hasDispatchedDelivery(orderId: number): boolean {
    const delivery = this.deliveryFor(orderId);
    return !!delivery && !['CREATED', 'PENDING'].includes(delivery.status);
  }
  isUpdating(id: number): boolean { return this.updatingOrderIds().has(id); }
  updateOrder(order: OrderDto, status: 'PROCESSING' | 'READY_FOR_PICKUP'): void {
    if (this.isUpdating(order.id) || (status === 'PROCESSING' ? !this.canProcess(order) : !this.canDispatch(order))) return;
    this.updatingOrderIds.update(ids => new Set([...ids, order.id]));
    this.orderService.updateMerchantOrderStatus(order.id, status).pipe(takeUntil(this.destroyed), finalize(() => this.updatingOrderIds.update(ids => { const next = new Set(ids); next.delete(order.id); return next; }))).subscribe({
      next: updated => {
        this.orders.update(orders => orders.map(existing => existing.id === updated.id ? updated : existing));
        this.toast.success('Order ' + updated.orderNumber + ': ' + this.statusLabel(updated.status) + '.');
        if (status === 'READY_FOR_PICKUP') this.loadDeliveries();
      },
      error: error => this.toast.error(this.errorMessage(error, 'Unable to update this order. Please retry.'))
    });
  }
  trackOrder(_index: number, order: OrderDto): number { return order.id; }
  statusLabel(status: string): string {
    const labels: Record<string, string> = { CREATED: 'Awaiting packing', AVAILABLE: 'Ready for Pickup', ASSIGNED: 'Courier assigned', ACCEPTED: 'Courier accepted', COD: 'Cash on Delivery', CASH_ON_DELIVERY: 'Cash on Delivery' };
    return labels[status] || status.toLowerCase().replace(/_/g, ' ').replace(/\b\w/g, letter => letter.toUpperCase());
  }
  private errorMessage(error: any, fallback: string): string { return error?.error?.message || fallback; }
}

