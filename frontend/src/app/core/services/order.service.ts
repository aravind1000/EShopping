import { Injectable, Injector } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, of, throwError, expand, reduce, EMPTY } from 'rxjs';
import { tap, catchError, map } from 'rxjs/operators';
import { environment } from '../../../environments/environment';
import { OrderDto, OrderCreateRequest, OrderCancelRequest } from '../models/order.models';
import { Page } from '../models/api-response.models';
import { ToastService } from './toast.service';
import { AuthService } from '../auth/auth.service';
import { NotificationService } from './notification.service';
import { WalletService } from './wallet.service';

@Injectable({ providedIn: 'root' })
export class OrderService {
  private readonly baseUrl = `${environment.apiBaseUrl}/api/v1/orders`;
  private readonly confirmed = new Map<number, OrderDto>();
  private cacheUserId?: number;
  constructor(private http: HttpClient, private toast: ToastService, private authService: AuthService,
    private notificationService: NotificationService, private injector: Injector) {}

  private cache(order: OrderDto): void {
    this.ensureSession();
    this.confirmed.set(order.id, order);
    // Compatibility snapshot only; reads and authorization always use the server.
    try { localStorage.setItem(`esz_orders_${this.cacheUserId}`, JSON.stringify([...this.confirmed.values()])); } catch {}
  }
  private ensureSession(): void {
    const id = this.authService.currentUser()?.id;
    if (id !== this.cacheUserId) { this.confirmed.clear(); this.cacheUserId = id; }
  }
  createOrder(request: OrderCreateRequest): Observable<OrderDto> { return this.checkout(request); }
  checkout(request: OrderCreateRequest): Observable<OrderDto> {
    return this.http.post<OrderDto>(`${this.baseUrl}/checkout`, request).pipe(
      tap(order => { this.cache(order); this.toast.success(`Order #${order.orderNumber} placed successfully!`); }),
      catchError(error => { this.toast.error(error?.error?.message || 'Unable to place your order. Please try again.'); return throwError(() => error); })
    );
  }
  getMyOrders(page = 0, size = 10): Observable<Page<OrderDto>> {
    const params = new HttpParams().set('page', page).set('size', size).set('sort', 'createdAt,desc');
    return this.http.get<Page<OrderDto>>(`${this.baseUrl}/my-orders`, { params }).pipe(tap(result => result.content.forEach(order => this.cache(order))));
  }
  private allMyOrders(): Observable<OrderDto[]> {
    return this.getMyOrders(0, 100).pipe(
      expand(page => page.last || page.number + 1 >= page.totalPages ? EMPTY : this.getMyOrders(page.number + 1, 100)),
      reduce((orders, page) => [...orders, ...page.content], [] as OrderDto[])
    );
  }
  getUserProductOrderStatus(productId: number): Observable<{ purchased: boolean; delivered: boolean; latestStatus?: string }> {
    if (!this.authService.currentUser()) return of({ purchased: false, delivered: false });
    return this.allMyOrders().pipe(map(orders => {
      const matching = orders.filter(order => order.status !== 'CANCELLED' && order.items.some(item => Number(item.productId) === Number(productId)));
      const delivered = matching.some(order => order.status === 'DELIVERED');
      return { purchased: matching.length > 0, delivered, latestStatus: delivered ? 'DELIVERED' : matching[0]?.status };
    }));
  }
  hasUserReceivedProduct(productId: number): Observable<boolean> { return this.getUserProductOrderStatus(productId).pipe(map(status => status.delivered)); }
  hasUserPurchasedProduct(productId: number): Observable<boolean> { return this.getUserProductOrderStatus(productId).pipe(map(status => status.purchased)); }
  hasUserReceivedProductSync(productId: number): boolean { this.ensureSession(); return [...this.confirmed.values()].some(order => order.status === 'DELIVERED' && order.items.some(item => item.productId === productId)); }
  hasUserPurchasedProductSync(productId: number): boolean { this.ensureSession(); return [...this.confirmed.values()].some(order => order.status !== 'CANCELLED' && order.items.some(item => item.productId === productId)); }
  getAllOrders(status?: string, page = 0, size = 10, sortDirection: 'desc' | 'asc' = 'desc'): Observable<Page<OrderDto>> {
    let params = new HttpParams().set('page', page).set('size', size).set('sort', `createdAt,${sortDirection}`);
    if (status) params = params.set('status', status);
    return this.http.get<Page<OrderDto>>(this.baseUrl, { params });
  }
  getMerchantOrders(page = 0, size = 20): Observable<Page<OrderDto>> {
    return this.http.get<Page<OrderDto>>(`${this.baseUrl}/merchant`, { params: new HttpParams().set('page', page).set('size', size) });
  }
  updateMerchantOrderStatus(id: number, status: 'PROCESSING' | 'READY_FOR_PICKUP', remarks?: string): Observable<OrderDto> {
    return this.http.patch<OrderDto>(`${this.baseUrl}/${id}/merchant-status`, { status, remarks });
  }
  getOrderById(id: number): Observable<OrderDto> { return this.http.get<OrderDto>(`${this.baseUrl}/${id}`).pipe(tap(order => this.cache(order))); }
  getOrderByTrackingNumber(orderNumber: string): Observable<OrderDto> {
    return this.http.get<OrderDto>(`${this.baseUrl}/number/${encodeURIComponent(orderNumber)}`).pipe(tap(order => this.cache(order)));
  }
  getOrderByIdSync(id: number): OrderDto | null { this.ensureSession(); return this.confirmed.get(id) || null; }
  enrichOrderWithDeliveryStatus(order: OrderDto): OrderDto { return order; }
  dispatchOrderDeliveredNotification(order: OrderDto, courierAgentName?: string, delivery?: any): void { /* Delivery events notify recipients on the server. */ }
  cancelOrder(id: number, reasonOrRequest?: string | OrderCancelRequest): Observable<OrderDto> {
    const payload = typeof reasonOrRequest === 'string' ? { reason: reasonOrRequest } : reasonOrRequest || { reason: 'Customer requested cancellation' };
    return this.http.post<OrderDto>(`${this.baseUrl}/${id}/cancel`, payload).pipe(
      tap(order => { this.cache(order); try { this.injector.get(WalletService).getWallet().subscribe({ error: () => {} }); } catch {} this.toast.info('Order cancelled.'); }),
      catchError(error => { this.toast.error(error?.error?.message || 'Unable to cancel your order. Please try again.'); return throwError(() => error); })
    );
  }
  requestOrderReturn(orderId: number, reason: string, remarks?: string): Observable<OrderDto> {
    return this.http.post<OrderDto>(`${this.baseUrl}/${orderId}/returns`, { reason, remarks }).pipe(tap(order => this.cache(order)));
  }
  reviewOrderReturn(orderId: number, approved: boolean, remarks: string): Observable<OrderDto> {
    return this.http.patch<OrderDto>(`${this.baseUrl}/${orderId}/returns/review`, { approved, remarks }).pipe(tap(order => this.cache(order)));
  }
  completeOrderReturn(orderId: number, remarks?: string): Observable<OrderDto> {
    return this.http.post<OrderDto>(`${this.baseUrl}/${orderId}/returns/complete`, { remarks }).pipe(tap(order => this.cache(order)));
  }
}
