import { FormBuilder } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { ProductDetailComponent } from './product-detail.component';

describe('Product details request lifecycle', () => {
  let component: ProductDetailComponent;
  let params: Subject<Record<string, string>>;
  let products: any, cart: any, orders: any, reviews: any, inventory: any, recommendations: any, router: any, toast: any, dialog: any;
  const product = (id: number) => ({ id, merchantId: 9, name: 'Product ' + id, price: 10, active: true, specifications: {} });
  const page = (number = 0) => ({ content: [{ id: number, productId: 2 }], number, totalPages: 3 });

  beforeEach(() => {
    params = new Subject();
    products = jasmine.createSpyObj('products', ['getProductById']); products.getProductById.and.callFake((id: number) => of(product(id)));
    cart = jasmine.createSpyObj('cart', ['addItem']); cart.addItem.and.returnValue(of({}));
    orders = jasmine.createSpyObj('orders', ['getUserProductOrderStatus']); orders.getUserProductOrderStatus.and.returnValue(of({ purchased: false, delivered: false }));
    reviews = jasmine.createSpyObj('reviews', ['getProductSummary', 'getProductReviews', 'hasUserReviewed', 'getRatingForProductSync', 'deleteReview']);
    reviews.getProductSummary.and.returnValue(of({ averageRating: 2, totalReviews: 1 }));
    reviews.getProductReviews.and.returnValue(of(page())); reviews.hasUserReviewed.and.returnValue(false);
    inventory = jasmine.createSpyObj('inventory', ['getInventory']); inventory.getInventory.and.returnValue(of({ availableStock: 8 }));
    recommendations = jasmine.createSpyObj('recommendations', ['getFrequentlyPurchasedTogether']); recommendations.getFrequentlyPurchasedTogether.and.returnValue(of(null));
    router = jasmine.createSpyObj('router', ['navigate']); toast = jasmine.createSpyObj('toast', ['error', 'info', 'warning']);
    dialog = jasmine.createSpyObj('dialog', ['confirm']);
    const auth = { currentUser: () => ({ id: 42, username: 'shopper' }), isAuthenticated: () => true, isCustomer: () => true, userRole: () => 'CUSTOMER' };
    component = new ProductDetailComponent({ params } as unknown as ActivatedRoute, router as Router,
      products, cart, orders, reviews, inventory, recommendations, auth as any, toast, new FormBuilder(), dialog);
    component.ngOnInit();
  });
  afterEach(() => component.ngOnDestroy());

  it('cancels stale product, stock, reviews, and purchase checks when the route changes', () => {
    const oldProduct = new Subject<any>(), oldStock = new Subject<any>(), oldReviews = new Subject<any>(), oldPurchase = new Subject<any>();
    products.getProductById.and.callFake((id: number) => id === 1 ? oldProduct : of(product(id)));
    inventory.getInventory.and.callFake((id: number) => id === 1 ? oldStock : of({ availableStock: 8 }));
    reviews.getProductReviews.and.callFake((id: number) => id === 1 ? oldReviews : of(page(2)));
    orders.getUserProductOrderStatus.and.callFake((id: number) => id === 1 ? oldPurchase : of({ purchased: false, delivered: false }));
    params.next({ id: '1' }); params.next({ id: '2' });
    oldProduct.next(product(1)); oldStock.next({ availableStock: 99 }); oldReviews.next(page(1));
    oldPurchase.next({ purchased: true, delivered: true, latestStatus: 'DELIVERED' });
    expect(component.product()?.id).toBe(2); expect(component.availableStock()).toBe(8);
    expect(component.reviewPage()).toBe(2); expect(component.hasReceived()).toBeFalse(); expect(component.latestOrderStatus()).toBeNull();
  });

  it('clears previous review eligibility while the next product purchase check is pending', () => {
    const pending = new Subject<any>();
    orders.getUserProductOrderStatus.and.callFake((id: number) => id === 1 ? of({ purchased: true, delivered: true, latestStatus: 'DELIVERED' }) : pending);
    params.next({ id: '1' }); expect(component.hasReceived()).toBeTrue();
    params.next({ id: '2' });
    expect(component.hasReceived()).toBeFalse(); expect(component.hasPurchased()).toBeFalse();
    expect(component.latestOrderStatus()).toBeNull(); expect(component.isCheckingPurchase()).toBeTrue();
  });

  it('keeps the most recently requested review page after out-of-order responses', () => {
    params.next({ id: '2' });
    const first = new Subject<any>(), second = new Subject<any>();
    reviews.getProductReviews.and.callFake((_id: number, index: number) => index === 1 ? first : second);
    component.loadReviews(1); component.loadReviews(2);
    second.next(page(2)); first.next(page(1));
    expect(component.reviewPage()).toBe(2);
  });

  it('rejects invalid product routes instead of showing an endless loading state', () => {
    params.next({ id: 'not-a-product' });
    expect(component.productError()).toContain('Invalid product ID');
    expect(products.getProductById).not.toHaveBeenCalled(); expect(inventory.getInventory).not.toHaveBeenCalled();
  });

  it('prevents repeated buy-now additions and cancels the old checkout redirect on route change', () => {
    params.next({ id: '1' }); const pending = new Subject<any>(); cart.addItem.and.returnValue(pending);
    component.buyNow(); component.buyNow(); component.addToCart();
    expect(cart.addItem).toHaveBeenCalledTimes(1);
    params.next({ id: '2' }); pending.next({}); pending.complete();
    expect(router.navigate).not.toHaveBeenCalled(); expect(component.isBuyingNow).toBeFalse();
  });

  it('shows stock failures as unavailable and allows retry', () => {
    inventory.getInventory.and.returnValue(throwError(() => new Error('offline')));
    params.next({ id: '1' }); expect(component.inventoryError()).toBeTruthy(); expect(component.availableStock()).toBe(0);
    inventory.getInventory.and.returnValue(of({ availableStock: 5 })); component.loadStock();
    expect(component.inventoryError()).toBe(''); expect(component.availableStock()).toBe(5);
  });

  it('does not delete a review after its confirmation belongs to an old route', async () => {
    params.next({ id: '1' }); let answer!: (value: boolean) => void;
    dialog.confirm.and.returnValue(new Promise<boolean>(resolve => answer = resolve));
    const deletion = component.deleteReview({ id: 8, customerId: 42 } as any);
    params.next({ id: '2' }); answer(true); await deletion;
    expect(reviews.deleteReview).not.toHaveBeenCalled();
  });
});
