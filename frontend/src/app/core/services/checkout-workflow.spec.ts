import { HttpClient, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Injector } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormBuilder } from '@angular/forms';
import { Router } from '@angular/router';
import { Observable, of, Subject } from 'rxjs';
import { environment } from '../../../environments/environment';
import { CheckoutComponent } from '../../features/customer/checkout/checkout.component';
import { AuthService } from '../auth/auth.service';
import { CartDto } from '../models/cart.models';
import { OrderCreateRequest, OrderDto } from '../models/order.models';
import { WalletDto } from '../models/wallet.models';
import { CartService } from './cart.service';
import { DeliveryService } from './delivery.service';
import { NotificationService } from './notification.service';
import { OrderService } from './order.service';
import { ProductService } from './product.service';
import { ProfileService } from './profile.service';
import { ToastService } from './toast.service';
import { WalletService } from './wallet.service';

const userId = 919191;
const request: OrderCreateRequest = {
  shippingAddressId: 7,
  paymentMethod: 'WALLET',
  items: [{ productId: 11, quantity: 2 }, { productId: 12, quantity: 1 }]
};
const order: OrderDto = {
  id: 77, orderNumber: 'ORD-SERVER-77', customerId: userId,
  customerUsername: 'workflow_test', customerEmail: 'workflow@example.test',
  status: 'CONFIRMED', paymentMethod: 'WALLET', totalAmount: 160,
  shippingAddressId: 7, shippingAddressSnapshot: 'Server address', items: [],
  createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z'
};
const cart: CartDto = {
  id: 8, customerId: userId, totalAmount: 100, totalItems: 3,
  items: [
    { id: 1, productId: 11, productName: 'First', quantity: 2, unitPrice: 30, totalPrice: 60 },
    { id: 2, productId: 12, productName: 'Second', quantity: 1, unitPrice: 40, totalPrice: 40 }
  ]
};
const wallet: WalletDto = {
  id: 4, userId, role: 'ROLE_CUSTOMER', balance: 725, currency: 'INR',
  status: 'ACTIVE', createdAt: order.createdAt, updatedAt: order.updatedAt
};

describe('Server-authoritative shopping workflow', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let toast: jasmine.SpyObj<ToastService>;
  let injector: jasmine.SpyObj<Injector>;
  let auth: AuthService;
  let savedStorage: Map<string, string | null>;
  const keys = [
    `esz_wallet_${userId}_balance`, `esz_wallet_${userId}_txns`,
    `esz_orders_${userId}`, `esz_cart_${userId}`, 'esz_all_orders',
    'esz_orders_data', 'esz_wallet_data', 'esz_wallet_txns', 'esz_cart_data',
    'esz_deliveries', 'esz_admin_platform_fees'
  ];
  const ordersUrl = `${environment.apiBaseUrl}/api/v1/orders`;
  const walletUrl = `${environment.apiBaseUrl}/api/v1/wallet`;
  const cartUrl = `${environment.apiBaseUrl}/api/v1/cart`;

  beforeEach(() => {
    savedStorage = new Map(keys.map(key => [key, localStorage.getItem(key)]));
    keys.forEach(key => localStorage.removeItem(key));
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
    toast = jasmine.createSpyObj('ToastService', ['success', 'error', 'info', 'warning']);
    injector = jasmine.createSpyObj('Injector', ['get']);
    auth = {
      currentUser: () => ({ id: userId, username: 'workflow_test', role: 'CUSTOMER' }),
      isAuthenticated: () => true, userRole: () => 'CUSTOMER'
    } as unknown as AuthService;
  });

  afterEach(() => {
    controller.verify();
    savedStorage.forEach((value, key) => {
      if (value === null) localStorage.removeItem(key);
      else localStorage.setItem(key, value);
    });
  });

  function orderService(): OrderService {
    return new OrderService(http, toast, auth, {} as NotificationService, injector);
  }

  function walletService(): WalletService {
    return new WalletService(http, toast, auth, injector);
  }

  it('propagates a rejected checkout without inventing an order or payment', () => {
    const error = jasmine.createSpy('error');
    orderService().checkout(request).subscribe({ next: () => fail('Checkout must fail'), error });
    controller.expectOne(`${ordersUrl}/checkout`).flush({ message: 'Insufficient wallet balance' }, { status: 400, statusText: 'Bad Request' });
    expect(error).toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith('Insufficient wallet balance');
    expect(toast.success).not.toHaveBeenCalled();
    expect(injector.get).not.toHaveBeenCalled();
    expect(localStorage.getItem(`esz_orders_${userId}`)).toBeNull();
  });

  it('uses a confirmed server order without creating a second delivery or debiting locally', () => {
    const next = jasmine.createSpy('next');
    orderService().checkout(request).subscribe(next);
    const req = controller.expectOne(`${ordersUrl}/checkout`);
    expect(req.request.body).toEqual(request);
    req.flush(order);
    expect(next).toHaveBeenCalledWith(order);
    expect(injector.get).not.toHaveBeenCalled();
    expect(JSON.parse(localStorage.getItem(`esz_orders_${userId}`)!)).toEqual([order]);
  });

  it('does not turn a cache write failure into a failed server checkout', () => {
    const service = orderService();
    const storageSpy = spyOn(Storage.prototype, 'setItem').and.throwError('Storage unavailable');
    const next = jasmine.createSpy('next');
    service.checkout(request).subscribe({ next, error: () => fail('Order already exists') });
    controller.expectOne(`${ordersUrl}/checkout`).flush(order);
    expect(next).toHaveBeenCalledWith(order);
    storageSpy.and.callThrough();
  });

  it('requests a return through the server without changing the wallet', () => {
    const service = orderService(), next = jasmine.createSpy('next');
    service.requestOrderReturn(order.id, 'The product arrived damaged.', 'Packaging was torn.').subscribe(next);
    const req = controller.expectOne(`${ordersUrl}/${order.id}/returns`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({reason: 'The product arrived damaged.', remarks: 'Packaging was torn.'});
    const updated = {...order, status: 'DELIVERED', returnEligible: false, returnRequest: {id: 22, status: 'REQUESTED', reason: 'The product arrived damaged.', requestedAt: order.updatedAt}};
    req.flush(updated);
    expect(next).toHaveBeenCalledWith(updated);
    expect(localStorage.getItem(`esz_wallet_${userId}_balance`)).toBeNull();
    expect(injector.get).not.toHaveBeenCalled();
  });

  it('does not change cached orders when a duplicate return is rejected', () => {
    localStorage.setItem(`esz_orders_${userId}`, JSON.stringify([order]));
    const error = jasmine.createSpy('error');
    orderService().requestOrderReturn(order.id, 'The product arrived damaged.').subscribe({next: () => fail('Duplicate return must fail'), error});
    controller.expectOne(`${ordersUrl}/${order.id}/returns`).flush({message: 'A return already exists'}, {status: 409, statusText: 'Conflict'});
    expect(error).toHaveBeenCalled();
    expect(JSON.parse(localStorage.getItem(`esz_orders_${userId}`)!)).toEqual([order]);
  });

  it('reviews and completes returns through distinct administrator operations', () => {
    const service = orderService();
    service.reviewOrderReturn(order.id, true, 'Damage confirmed.').subscribe();
    const review = controller.expectOne(`${ordersUrl}/${order.id}/returns/review`);
    expect(review.request.method).toBe('PATCH');
    expect(review.request.body).toEqual({approved: true, remarks: 'Damage confirmed.'});
    review.flush(order);
    service.completeOrderReturn(order.id, 'All items received.').subscribe();
    const completion = controller.expectOne(`${ordersUrl}/${order.id}/returns/complete`);
    expect(completion.request.method).toBe('POST');
    expect(completion.request.body).toEqual({remarks: 'All items received.'});
    completion.flush({...order, status: 'RETURNED'});
    expect(localStorage.getItem(`esz_wallet_${userId}_balance`)).toBeNull();
  });

  it('preserves an order and wallet when cancellation is rejected', () => {
    localStorage.setItem(`esz_orders_${userId}`, JSON.stringify([order]));
    const error = jasmine.createSpy('error');
    orderService().cancelOrder(order.id).subscribe({ next: () => fail('Cancellation must fail'), error });
    controller.expectOne(`${ordersUrl}/${order.id}/cancel`).flush({ message: 'Cannot cancel shipped order' }, { status: 409, statusText: 'Conflict' });
    expect(error).toHaveBeenCalled();
    expect(JSON.parse(localStorage.getItem(`esz_orders_${userId}`)!)[0].status).toBe('CONFIRMED');
    expect(injector.get).not.toHaveBeenCalled();
    expect(toast.info).not.toHaveBeenCalled();
  });

  it('refreshes the server wallet after cancellation without requesting a top-up', () => {
    const walletStub = jasmine.createSpyObj('WalletService', ['getWallet', 'topUp']);
    walletStub.getWallet.and.returnValue(of(wallet));
    injector.get.and.returnValue(walletStub);
    orderService().cancelOrder(order.id).subscribe();
    const cancelled = { ...order, status: 'CANCELLED' };
    controller.expectOne(`${ordersUrl}/${order.id}/cancel`).flush(cancelled);
    expect(walletStub.getWallet).toHaveBeenCalledTimes(1);
    expect(walletStub.topUp).not.toHaveBeenCalled();
    expect(JSON.parse(localStorage.getItem(`esz_orders_${userId}`)!)[0]).toEqual(cancelled);
  });

  it('does not credit balance or create a transaction when top-up fails', () => {
    localStorage.setItem(`esz_wallet_${userId}_balance`, '100.00');
    const service = walletService();
    const error = jasmine.createSpy('error');
    service.topUp(50).subscribe({ next: () => fail('Top-up must fail'), error });
    controller.expectOne(`${walletUrl}/top-up`).flush({}, { status: 503, statusText: 'Unavailable' });
    expect(error).toHaveBeenCalled();
    expect(service.balance()).toBe(0);
    expect(localStorage.getItem(`esz_wallet_${userId}_txns`)).toBeNull();
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('uses the wallet response balance instead of adding to a stale local balance', () => {
    localStorage.setItem(`esz_wallet_${userId}_balance`, '100.00');
    const service = walletService();
    const next = jasmine.createSpy('next');
    service.topUp(50).subscribe(next);
    const req = controller.expectOne(`${walletUrl}/top-up`);
    expect(req.request.body.amount).toBe(50);
    expect(req.request.body.referenceId).toMatch(/^[0-9a-f-]{36}$/);
    req.flush(wallet);
    expect(next).toHaveBeenCalledWith(wallet);
    expect(service.balance()).toBe(725);
    expect(localStorage.getItem(`esz_wallet_${userId}_txns`)).toBeNull();
  });

  it('rejects invalid top-up amounts instead of silently charging a default amount', () => {
    const service = walletService();
    [0, -1, NaN, Infinity].forEach(amount => {
      service.topUp(amount).subscribe({ next: () => fail('Invalid amount'), error: () => {} });
    });
    controller.expectNone(`${walletUrl}/top-up`);
    expect(service.balance()).toBe(0);
  });

  it('propagates wallet read errors without fabricating a wallet response', () => {
    const next = jasmine.createSpy('next');
    const error = jasmine.createSpy('error');
    walletService().getWallet().subscribe({ next, error });
    controller.expectOne(`${walletUrl}/me`).flush({}, { status: 503, statusText: 'Unavailable' });
    expect(next).not.toHaveBeenCalled();
    expect(error).toHaveBeenCalled();
  });

  it('keeps an authoritative empty transaction history empty', () => {
    localStorage.setItem(`esz_wallet_${userId}_txns`, JSON.stringify([{ id: 99, amount: 50, balanceAfter: 50 }]));
    const next = jasmine.createSpy('next');
    walletService().getTransactions().subscribe(next);
    const page = { content: [], totalElements: 0, totalPages: 0, number: 0 };
    controller.expectOne(req => req.url === `${walletUrl}/transactions`).flush(page);
    expect(next).toHaveBeenCalledWith(page);
  });

  it('propagates rejected merchant handovers without crediting money or announcing success', () => {
    const delivery = { id: 88, orderId: order.id, customerId: userId, status: 'RETURN_REQUESTED',
      grossAmount: 100, paymentMethod: 'WALLET' };
    localStorage.setItem('esz_deliveries', JSON.stringify([delivery]));
    localStorage.setItem(`esz_wallet_${userId}_balance`, '100.00');
    const before = new Map(keys.map(key => [key, localStorage.getItem(key)]));
    const error = jasmine.createSpy('error');
    const service = new DeliveryService(http);
    service.completeMerchantHandover(delivery.id, 'Merchant receiver', 'Items received').subscribe({
      next: () => fail('The server rejected the handover'), error
    });
    const request = controller.expectOne(`${environment.apiBaseUrl}/api/v1/delivery/returns/${delivery.id}/status`);
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({status: 'RETURNED_TO_MERCHANT', remarks: 'Items received', receivedBy: 'Merchant receiver'});
    request.flush({message: 'Return pickup is not assigned to you'}, {status: 403, statusText: 'Forbidden'});
    expect(error).toHaveBeenCalled();
    before.forEach((value, key) => expect(localStorage.getItem(key)).toBe(value));
    expect(injector.get).not.toHaveBeenCalled();
  });

  ['add', 'update', 'remove', 'clear'].forEach(operation => {
    it(`preserves the server cart when ${operation} fails`, () => {
      const products = { getProductByIdSync: () => undefined } as unknown as ProductService;
      const service = new CartService(http, {} as Router, toast, auth, products);
      controller.expectOne(cartUrl).flush(cart);
      const error = jasmine.createSpy('error');
      const result: Observable<unknown> = operation === 'add' ? service.addItem(11) : operation === 'update'
        ? service.updateQuantity(11, 4) : operation === 'remove' ? service.removeItem(11) : service.clearCart();
      result.subscribe({ next: () => fail('Mutation must fail'), error });
      controller.expectOne(req => req.url.startsWith(cartUrl)).flush({}, { status: 503, statusText: 'Unavailable' });
      expect(error).toHaveBeenCalled();
      expect(service.cart()).toEqual(cart);
      expect(toast.success).not.toHaveBeenCalled();
      expect(toast.info).not.toHaveBeenCalled();
    });
  });
});

describe('CheckoutComponent cart submission', () => {
  let component: CheckoutComponent;
  let orders: jasmine.SpyObj<OrderService>;
  let carts: jasmine.SpyObj<CartService>;
  let wallets: jasmine.SpyObj<WalletService>;
  let router: jasmine.SpyObj<Router>;
  let response: Subject<OrderDto>;

  beforeEach(() => {
    orders = jasmine.createSpyObj('OrderService', ['checkout']);
    carts = jasmine.createSpyObj('CartService', ['cart', 'totalAmount', 'clearCart']);
    wallets = jasmine.createSpyObj('WalletService', ['getWallet', 'wallet']);
    router = jasmine.createSpyObj('Router', ['navigate']);
    carts.cart.and.returnValue(cart);
    carts.clearCart.and.returnValue(of(void 0));
    wallets.getWallet.and.returnValue(of(wallet));
    response = new Subject<OrderDto>();
    orders.checkout.and.returnValue(response);
    component = new CheckoutComponent(carts, wallets, {} as ProfileService, orders,
      jasmine.createSpyObj('ToastService', ['error', 'warning']), new FormBuilder(), router);
    component.selectedAddressId = 7;
    component.selectedPaymentMethod = 'COD';
  });

  it('submits all items once and waits for confirmation before clearing the cart', () => {
    component.onPlaceOrder();
    component.onPlaceOrder();
    expect(orders.checkout).toHaveBeenCalledTimes(1);
    expect(orders.checkout.calls.mostRecent().args[0].items).toEqual(request.items);
    expect(carts.clearCart).not.toHaveBeenCalled();
    response.next(order);
    expect(carts.clearCart).toHaveBeenCalledTimes(1);
    expect(wallets.getWallet).toHaveBeenCalledTimes(1);
    expect(router.navigate).toHaveBeenCalledWith(['/order-success', order.id]);
  });

  it('preserves the cart and allows retry when checkout fails', () => {
    component.onPlaceOrder();
    response.error(new Error('Checkout failed'));
    expect(component.isSubmitting).toBeFalse();
    expect(carts.clearCart).not.toHaveBeenCalled();
    expect(wallets.getWallet).not.toHaveBeenCalled();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('keeps the completed order visible if cart cleanup fails', () => {
    const cleanup = new Subject<void>();
    carts.clearCart.and.returnValue(cleanup);
    component.onPlaceOrder();
    response.next(order);
    cleanup.error(new Error('Cart service unavailable'));
    component.onPlaceOrder();
    expect(router.navigate).toHaveBeenCalledWith(['/order-success', order.id]);
    expect(orders.checkout).toHaveBeenCalledTimes(1);
  });
});
