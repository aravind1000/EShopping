import { Injector } from '@angular/core';
import { HttpClient, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { AuthService } from '../../../core/auth/auth.service';
import { Page } from '../../../core/models/api-response.models';
import { DeliveryDto } from '../../../core/models/delivery.models';
import { OrderDto } from '../../../core/models/order.models';
import { ProductDto } from '../../../core/models/product.models';
import { DeliveryService } from '../../../core/services/delivery.service';
import { NotificationService } from '../../../core/services/notification.service';
import { OrderService } from '../../../core/services/order.service';
import { ProductService } from '../../../core/services/product.service';
import { ToastService } from '../../../core/services/toast.service';
import { WalletService } from '../../../core/services/wallet.service';
import { MerchantDashboardComponent } from './merchant-dashboard.component';

function page<T>(content: T[], number = 0, totalPages = 1, totalElements = content.length): Page<T> {
  return { content, number, totalPages, totalElements, last: number + 1 >= totalPages, first: number === 0,
    size: content.length, numberOfElements: content.length, empty: !content.length } as Page<T>;
}
const auth = { currentUser: () => ({ id: 42, role: 'MERCHANT', username: 'merchant_test' }) } as AuthService;
const order = { id: 77, orderNumber: 'ORD-77', status: 'CONFIRMED', customerUsername: 'Customer',
  items: [{ productId: 11, productName: 'Real product', merchantId: 42, quantity: 2, unitPrice: 25, totalPrice: 50 }] } as OrderDto;

describe('Merchant dashboard operations', () => {
  let component: MerchantDashboardComponent;
  let products: jasmine.SpyObj<ProductService>;
  let wallet: jasmine.SpyObj<WalletService>;
  let deliveries: jasmine.SpyObj<DeliveryService>;
  let orders: jasmine.SpyObj<OrderService>;
  let toast: jasmine.SpyObj<ToastService>;
  beforeEach(() => {
    products = jasmine.createSpyObj('ProductService', ['getMerchantProducts']);
    wallet = jasmine.createSpyObj('WalletService', ['getMerchantWallet', 'getMerchantSettlements', 'getMerchantTransactions']);
    deliveries = jasmine.createSpyObj('DeliveryService', ['getMerchantDeliveries']);
    orders = jasmine.createSpyObj('OrderService', ['getMerchantOrders', 'updateMerchantOrderStatus']);
    toast = jasmine.createSpyObj('ToastService', ['success', 'error']);
    products.getMerchantProducts.and.returnValue(of(page<ProductDto>([])));
    deliveries.getMerchantDeliveries.and.returnValue(of(page<DeliveryDto>([])));
    orders.getMerchantOrders.and.returnValue(of(page([order])));
    component = new MerchantDashboardComponent(products, wallet, deliveries, orders, toast, auth);
  });
  afterEach(() => component.ngOnDestroy());

  it('counts all listing pages rather than only the first 50 listings', () => {
    products.getMerchantProducts.and.callFake(index => of(index === 0
      ? page([{ id: 1, active: true } as ProductDto], 0, 2, 2)
      : page([{ id: 2, active: false } as ProductDto], 1, 2, 2)));
    component.loadProducts();
    expect(products.getMerchantProducts.calls.allArgs()).toEqual([[0, 100], [1, 100]]);
    expect(component.products().length).toBe(2);
    expect(component.activeCount()).toBe(1);
    expect(component.inactiveCount()).toBe(1);
  });

  it('lists orders even before any delivery record exists', () => {
    component.loadOrders();
    expect(component.visibleOrders()).toEqual([order]);
    expect(component.canDispatch(order)).toBeTrue();
    expect(component.deliveryFor(order.id)).toBeUndefined();
  });

  it('filters and paginates every order page and resets pagination on search', () => {
    const first = Array.from({ length: 10 }, (_, index) => ({ ...order, id: index, orderNumber: 'ORD-' + index }));
    orders.getMerchantOrders.and.callFake(index => of(index === 0 ? page(first, 0, 2, 11) : page([order], 1, 2, 11)));
    component.loadOrders();
    component.orderPage.set(1);
    expect(component.visibleOrders()).toEqual([order]);
    component.setOrderQuery('ORD-77');
    expect(component.orderPage()).toBe(0);
    expect(component.filteredOrders()).toEqual([order]);
  });

  it('never substitutes another product or another merchant item for missing item data', () => {
    component.products.set([{ id: 99, name: 'Unrelated product' } as ProductDto]);
    expect(component.getOrderItems({ ...order, items: [] })).toEqual([]);
    expect(component.getOrderItems({ ...order, items: [{ ...order.items[0], merchantId: 43 }] })).toEqual([]);
    expect(component.getOrderItems(order)).toEqual(order.items);
  });

  it('dispatches through the order workflow and trusts the returned order and shipment', () => {
    const updated = { ...order, status: 'READY_FOR_PICKUP' as const };
    orders.updateMerchantOrderStatus.and.returnValue(of(updated));
    component.orders.set([order]);
    component.updateOrder(order, 'READY_FOR_PICKUP');
    expect(orders.updateMerchantOrderStatus).toHaveBeenCalledOnceWith(77, 'READY_FOR_PICKUP');
    expect(component.orders()).toEqual([updated]);
    expect(deliveries.getMerchantDeliveries).toHaveBeenCalled();
    expect(component.canDispatch(updated)).toBeFalse();
    expect(toast.success).toHaveBeenCalledWith('Order ORD-77: Ready For Pickup.');
  });

  it('preserves the original order after rejected dispatch and allows retry', () => {
    orders.updateMerchantOrderStatus.and.returnValue(throwError(() => ({ error: { message: 'Save a merchant pickup address first.' } })));
    component.orders.set([order]);
    component.updateOrder(order, 'READY_FOR_PICKUP');
    expect(component.orders()).toEqual([order]);
    expect(toast.success).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith('Save a merchant pickup address first.');
    expect(component.isUpdating(77)).toBeFalse();
  });

  it('prevents duplicate submissions and does not dispatch cancelled orders', () => {
    const result = new Subject<OrderDto>();
    orders.updateMerchantOrderStatus.and.returnValue(result);
    component.updateOrder(order, 'PROCESSING');
    component.updateOrder(order, 'READY_FOR_PICKUP');
    component.updateOrder({ ...order, id: 78, status: 'CANCELLED' }, 'READY_FOR_PICKUP');
    expect(orders.updateMerchantOrderStatus).toHaveBeenCalledTimes(1);
    result.next({ ...order, status: 'PROCESSING' }); result.complete();
    expect(component.isUpdating(77)).toBeFalse();
  });

  it('requests settlement filters and pages without retaining the previous filter page', () => {
    wallet.getMerchantSettlements.and.returnValue(of(page([], 0, 0, 0)));
    component.settlementPage.set(4);
    component.setSettlementStatus('COMPLETED');
    expect(wallet.getMerchantSettlements).toHaveBeenCalledOnceWith('COMPLETED', 0, 10);
    expect(component.settlementPage()).toBe(0);
  });
});

describe('Merchant API server authority', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let orderService: OrderService;
  let deliveryService: DeliveryService;
  let walletService: WalletService;
  const keys = ['esz_all_orders', 'esz_deliveries', 'esz_orders_data', 'esz_wallet_data', 'esz_wallet_txns', 'esz_wallet_42_balance'];
  let saved: Map<string, string | null>;
  beforeEach(() => {
    saved = new Map(keys.map(key => [key, localStorage.getItem(key)]));
    localStorage.setItem('esz_all_orders', JSON.stringify([order]));
    localStorage.setItem('esz_deliveries', JSON.stringify([{ id: 99, orderId: 77, merchantId: 42, status: 'CREATED' }]));
    localStorage.setItem('esz_wallet_42_balance', '99999');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpClient); controller = TestBed.inject(HttpTestingController);
    const toast = jasmine.createSpyObj('ToastService', ['success', 'error']);
    const injector = {} as Injector;
    orderService = new OrderService(http, toast, auth, {} as NotificationService, injector);
    deliveryService = new DeliveryService(http);
    walletService = new WalletService(http, toast, auth, injector);
  });
  afterEach(() => {
    controller.verify();
    saved.forEach((value, key) => value === null ? localStorage.removeItem(key) : localStorage.setItem(key, value));
  });
  const base = environment.apiBaseUrl;

  it('keeps a successful empty merchant response empty despite cached orders and shipments', () => {
    orderService.getMerchantOrders().subscribe(result => expect(result.content).toEqual([]));
    controller.expectOne(request => request.url === base + '/api/v1/orders/merchant').flush(page([]));
    deliveryService.getMerchantDeliveries().subscribe(result => expect(result.content).toEqual([]));
    controller.expectOne(request => request.url === base + '/api/v1/delivery/merchant/my-orders').flush(page([]));
  });

  it('propagates merchant order read failure instead of exposing cached cross-account orders', () => {
    const error = jasmine.createSpy('error');
    orderService.getMerchantOrders().subscribe({ next: () => fail('Expected API failure'), error });
    controller.expectOne(request => request.url === base + '/api/v1/orders/merchant').flush({}, { status: 503, statusText: 'Unavailable' });
    expect(error).toHaveBeenCalled();
  });

  it('does not invent a successful dispatch or mutate a cached shipment after API rejection', () => {
    const stored = localStorage.getItem('esz_deliveries');
    const error = jasmine.createSpy('error');
    deliveryService.markReadyForPickup(99).subscribe({ next: () => fail('Expected API failure'), error });
    controller.expectOne(base + '/api/v1/delivery/99/ready-for-pickup').flush({}, { status: 400, statusText: 'Bad Request' });
    expect(error).toHaveBeenCalled();
    expect(localStorage.getItem('esz_deliveries')).toBe(stored);
  });

  it('uses the merchant order transition endpoint', () => {
    orderService.updateMerchantOrderStatus(77, 'PROCESSING').subscribe();
    const request = controller.expectOne(base + '/api/v1/orders/77/merchant-status');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body.status).toBe('PROCESSING');
    request.flush({ ...order, status: 'PROCESSING' });
  });

  it('does not replace unavailable financial data with a local customer balance or fake empty ledger', () => {
    const error = jasmine.createSpy('error');
    walletService.getMerchantWallet().subscribe({ next: () => fail('Expected wallet failure'), error });
    controller.expectOne(base + '/api/v1/merchant/wallet').flush({}, { status: 503, statusText: 'Unavailable' });
    walletService.getMerchantSettlements().subscribe({ next: () => fail('Expected ledger failure'), error });
    controller.expectOne(request => request.url === base + '/api/v1/merchant/settlements').flush({}, { status: 503, statusText: 'Unavailable' });
    expect(error).toHaveBeenCalledTimes(2);
  });
});
