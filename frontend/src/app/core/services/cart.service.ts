import { Injectable, signal, computed } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { Observable, tap, of, catchError, throwError, finalize, filter, EMPTY } from 'rxjs';
import { environment } from '../../../environments/environment';
import { CartDto, CartItemDto, AddToCartRequest, UpdateCartItemRequest } from '../models/cart.models';
import { ToastService } from './toast.service';
import { AuthService } from '../auth/auth.service';
import { ProductService } from './product.service';

const CART_STORAGE_KEY = 'esz_cart_data';

@Injectable({
  providedIn: 'root'
})
export class CartService {
  private readonly baseUrl = `${environment.apiBaseUrl}/api/v1/cart`;

  private cartSignal = signal<CartDto | null>(this.getStoredCart());
  private owner = '';
  private sessionVersion = 0;
  private loadSequence = 0;
  public cart = computed(() => this.owner === this.identity() ? this.cartSignal() : null);
  readonly isLoading = signal(false);
  readonly loadError = signal('');
  public totalItems = computed(() => this.cart()?.totalItems ?? 0);
  public subtotalAmount = computed(() => {
    const items = this.cart()?.items || [];
    if (items.length > 0) {
      return Number(items.reduce((sum, item) => sum + (item.totalPrice || 0), 0).toFixed(2));
    }
    return Number((this.cart()?.totalAmount ?? 0).toFixed(2));
  });
  public readonly freeDeliveryThreshold = 500;
  public readonly deliveryFeeRate = 60;
  public deliveryFee = computed(() => {
    const subtotal = this.subtotalAmount();
    return (subtotal > 0 && subtotal < 500) ? 60 : 0;
  });
  public totalAmount = computed(() => {
    const subtotal = this.subtotalAmount();
    const fee = this.deliveryFee();
    return Number((subtotal + fee).toFixed(2));
  });
  public amountNeededForFreeDelivery = computed(() => {
    const subtotal = this.subtotalAmount();
    return (subtotal > 0 && subtotal < 500) ? Number((500 - subtotal).toFixed(2)) : 0;
  });

  constructor(
    private http: HttpClient,
    private router: Router,
    private toast: ToastService,
    private authService: AuthService,
    private productService: ProductService
  ) {
    this.owner = this.identity();
    this.loadCart().subscribe({ error: () => {} });
  }

  private identity(): string {
    const user = this.authService.currentUser();
    return this.authService.isAuthenticated() && user?.role === 'CUSTOMER' ? `${user.id}:${user.username}:CUSTOMER` : '';
  }
  private scoped<T>(request: Observable<T>): Observable<T> {
    const owner = this.identity();
    if (owner !== this.owner) {
      this.owner = owner; this.sessionVersion++; this.cartSignal.set(null); this.loadError.set('');
    }
    const version = this.sessionVersion;
    return request.pipe(filter(() => version === this.sessionVersion && owner === this.identity()),
      catchError(error => version === this.sessionVersion && owner === this.identity() ? throwError(() => error) : EMPTY));
  }

  private getUserCartKey(): string {
    const user = this.authService.currentUser();
    const identifier = user?.id ? String(user.id) : (user?.username ? user.username.toLowerCase() : 'anonymous');
    return `esz_cart_${identifier}`;
  }

  private getStoredCart(): CartDto | null {
    localStorage.removeItem(CART_STORAGE_KEY);
    if (!this.authService?.isAuthenticated() || this.authService?.userRole() !== 'CUSTOMER') {
      return null;
    }
    try {
      const data = localStorage.getItem(this.getUserCartKey());
      return data ? JSON.parse(data) : null;
    } catch {
      return null;
    }
  }

  private saveStoredCart(cart: CartDto | null): void {
    const key = this.getUserCartKey();
    try {
      if (cart && this.authService.isAuthenticated()) localStorage.setItem(key, JSON.stringify(cart));
      else localStorage.removeItem(key);
    } catch {}
    this.cartSignal.set(cart);
  }

  loadCart(): Observable<CartDto | null> {
    if (!this.authService.isAuthenticated() || this.authService.userRole() !== 'CUSTOMER') {
      this.cartSignal.set(null);
      return of(null);
    }

    this.isLoading.set(true); this.loadError.set('');
    const sequence = ++this.loadSequence;
    return this.scoped(this.http.get<CartDto>(this.baseUrl)).pipe(
      filter(() => sequence === this.loadSequence),
      tap({
        next: (cart) => {
          if (cart) {
            this.saveStoredCart(cart);
          }
        }
      }),
      catchError(error => {
        this.loadError.set(error?.error?.message || 'Unable to load your cart. Please retry.');
        return throwError(() => error);
      }), finalize(() => { if (sequence === this.loadSequence) this.isLoading.set(false); })
    );
  }

  addItem(productId: number, quantity: number = 1, productInfo?: any): Observable<CartDto> {
    if (!this.authService.isAuthenticated()) {
      this.toast.info('Please log in to add items to your cart.');
      this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
      return throwError(() => new Error('Authentication required'));
    }

    if (this.authService.userRole() !== 'CUSTOMER') {
      this.toast.warning('Only customer accounts can add items to the cart.');
      return throwError(() => new Error('Customer role required'));
    }

    const prod = productInfo || this.productService.getProductByIdSync(Number(productId));
    if (prod && prod.active === false) {
      this.toast.error('This product is currently inactive and cannot be purchased.');
      return throwError(() => new Error('Product is inactive'));
    }

    const request: AddToCartRequest = { productId, quantity };
    this.loadSequence++; this.isLoading.set(false);
    return this.scoped(this.http.post<CartDto>(`${this.baseUrl}/items`, request)).pipe(
      tap(cart => {
        this.saveStoredCart(cart);
        this.toast.success('Item added to cart!');
      }),
      catchError((err) => {
        this.toast.error(err?.error?.message || 'Unable to add this item to your cart. Please try again.');
        return throwError(() => err);
      })
    );
  }

  updateQuantity(productId: number, quantity: number): Observable<CartDto> {
    if (quantity <= 0) return this.removeItem(productId);
    const request: UpdateCartItemRequest = { quantity };
    this.loadSequence++; this.isLoading.set(false);
    return this.scoped(this.http.put<CartDto>(`${this.baseUrl}/items/${productId}`, request)).pipe(
      tap(cart => {
        this.saveStoredCart(cart);
        this.toast.info('Cart updated.');
      }),
      catchError(error => {
        this.toast.error(error?.error?.message || 'Unable to update your cart. Please try again.');
        return throwError(() => error);
      })
    );
  }

  removeItem(productId: number): Observable<CartDto> {
    this.loadSequence++; this.isLoading.set(false);
    return this.scoped(this.http.delete<CartDto>(`${this.baseUrl}/items/${productId}`)).pipe(
      tap(cart => {
        this.saveStoredCart(cart);
        this.toast.info('Item removed from cart.');
      }),
      catchError(error => {
        this.toast.error(error?.error?.message || 'Unable to remove this item. Please try again.');
        return throwError(() => error);
      })
    );
  }

  clearCart(): Observable<void> {
    this.loadSequence++; this.isLoading.set(false);
    return this.scoped(this.http.delete<void>(this.baseUrl)).pipe(
      tap(() => {
        this.saveStoredCart(null);
        this.toast.info('Cart cleared.');
      }),
      catchError(error => {
        this.toast.error(error?.error?.message || 'Unable to clear your cart. Please try again.');
        return throwError(() => error);
      })
    );
  }

  resetLocalState(): void {
    this.sessionVersion++; this.loadSequence++; this.owner = this.identity();
    this.isLoading.set(false); this.loadError.set('');
    this.saveStoredCart(null);
  }
}
