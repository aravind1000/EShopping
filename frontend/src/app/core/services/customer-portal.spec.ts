import { provideHttpClient, HttpClient } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { Injector } from '@angular/core';
import { Router, ActivatedRoute } from '@angular/router';
import { FormBuilder } from '@angular/forms';
import { of, Subject, throwError, Observable } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { OrderDto } from '../models/order.models';
import { ReviewDto } from '../models/review.models';
import { Page } from '../models/api-response.models';
import { environment } from '../../../environments/environment';
import { CartService } from './cart.service';
import { OrderService } from './order.service';
import { WalletService } from './wallet.service';
import { ReviewService } from './review.service';
import { ProductService } from './product.service';
import { RecommendationService } from './recommendation.service';
import { InventoryService } from './inventory.service';
import { ToastService } from './toast.service';
import { DialogService } from './dialog.service';
import { NotificationService } from './notification.service';
import { ProductDetailComponent } from '../../features/public/product-detail/product-detail.component';
import { NotificationsComponent } from '../../features/customer/notifications/notifications.component';
import { InvoiceModalComponent } from '../../shared/components/invoice-modal/invoice-modal.component';
const base=environment.apiBaseUrl;
const page=(content:any[]=[],number=0,totalPages=1)=>({content,number,totalPages,totalElements:content.length,last:number+1>=totalPages}) as Page<any>;
const review:ReviewDto={id:1,productId:9,customerId:42,customerUsername:'customer',rating:5,title:'Great',comment:'Works well',createdAt:'2026-10-15T00:00:00Z'};

describe('Customer portal server integrity',()=>{
  let http:HttpClient,controller:HttpTestingController,toast:jasmine.SpyObj<ToastService>,auth:AuthService;
  beforeEach(()=>{
    TestBed.configureTestingModule({providers:[provideHttpClient(),provideHttpClientTesting()]});http=TestBed.inject(HttpClient);controller=TestBed.inject(HttpTestingController);
    toast=jasmine.createSpyObj('toast',['success','info','warning','error']);
    auth={currentUser:()=>({id:42,username:'customer',role:'CUSTOMER'}),isAuthenticated:()=>true,userRole:()=> 'CUSTOMER'} as unknown as AuthService;
  });
  afterEach(()=>controller.verify());
  it('does not restore seeded reviews when the server returns an empty page',()=>{
    const service=new ReviewService(http,toast,auth);service.getProductReviews(9).subscribe(result=>expect(result.content).toEqual([]));
    controller.expectOne(request=>request.url===base+'/api/v1/reviews/product/9').flush(page());
    expect(service.getStoredReviews()).toEqual([]);
  });
  ['create','update','delete'].forEach(action=>it('does not announce a failed review '+action+' as success',()=>{
    const service=new ReviewService(http,toast,auth),error=jasmine.createSpy('error');
    const request: Observable<unknown>=action==='create'?service.createReview({...review}):action==='update'?service.updateReview(1,{rating:4,title:'Updated',comment:'Updated review'}):service.deleteReview(1);
    request.subscribe({next:()=>fail('Server rejected mutation'),error});controller.expectOne(request=>request.url.startsWith(base+'/api/v1/reviews')).flush({message:'Unavailable'},{status:503,statusText:'Unavailable'});
    expect(error).toHaveBeenCalled();expect(toast.success).not.toHaveBeenCalled();expect(toast.info).not.toHaveBeenCalled();expect(service.getStoredReviews()).toEqual([]);
  }));
  it('preserves authoritative empty order history and rejects unavailable order details',()=>{
    const service=new OrderService(http,toast,auth,{} as NotificationService,{} as Injector);
    service.getMyOrders().subscribe(result=>expect(result.content).toEqual([]));controller.expectOne(request=>request.url.endsWith('/orders/my-orders')).flush(page());
    const error=jasmine.createSpy('error');service.getOrderById(999).subscribe({next:()=>fail('No browser fallback'),error});controller.expectOne(base+'/api/v1/orders/999').flush({}, {status:404,statusText:'Not found'});expect(error).toHaveBeenCalled();
  });
  it('looks up an order number using the supported backend route',()=>{
    const service=new OrderService(http,toast,auth,{} as NotificationService,{} as Injector);
    service.getOrderByTrackingNumber('ORD-123').subscribe(result=>expect(result.id).toBe(1));controller.expectOne(base+'/api/v1/orders/number/ORD-123').flush({id:1});
  });
  it('checks older order pages before declaring product review eligibility',()=>{
    const service=new OrderService(http,toast,auth,{} as NotificationService,{} as Injector);
    service.getUserProductOrderStatus(9).subscribe(result=>expect(result).toEqual({purchased:true,delivered:true,latestStatus:'DELIVERED'}));
    controller.expectOne(request=>request.url.endsWith('/orders/my-orders')&&request.params.get('page')==='0').flush(page([{id:1,status:'DELIVERED',items:[{productId:8}]}],0,2));
    controller.expectOne(request=>request.url.endsWith('/orders/my-orders')&&request.params.get('page')==='1').flush(page([{id:2,status:'DELIVERED',items:[{productId:9}]}],1,2));
  });
  it('surfaces a rejected return request without mutating an order',()=>{
    const service=new OrderService(http,toast,auth,{} as NotificationService,{} as Injector),error=jasmine.createSpy('error');service.requestOrderReturn(1,'Not needed').subscribe({next:()=>fail('Return rejected by server'),error});controller.expectOne(base+'/api/v1/orders/1/returns').flush({message:'Unavailable'},{status:503,statusText:'Unavailable'});expect(error).toHaveBeenCalled();expect(toast.success).not.toHaveBeenCalled();
  });
  it('propagates financial history and commission outages without invented values',()=>{
    const service=new WalletService(http,toast,auth,{} as Injector),error=jasmine.createSpy('error');
    service.getTransactions().subscribe({next:()=>fail('No fake ledger'),error});controller.expectOne(request=>request.url.endsWith('/wallet/transactions')).flush({},{status:503,statusText:'Unavailable'});
    service.getAdminCommissions().subscribe({next:()=>fail('No fake commission'),error});controller.expectOne(base+'/api/v1/admin/commissions').flush({},{status:503,statusText:'Unavailable'});expect(error).toHaveBeenCalledTimes(2);
  });
  it('holds actual wallet metadata and clears it when the session resets',()=>{
    const service=new WalletService(http,toast,auth,{} as Injector);
    expect(service.wallet()).toBeNull();
    const wallet={id:800,userId:42,role:'ROLE_CUSTOMER',balance:75,currency:'INR',status:'ACTIVE',createdAt:'2026-10-01'};
    service.getWallet().subscribe();controller.expectOne(base+'/api/v1/wallet/me').flush(wallet);
    expect(service.wallet()?.id).toBe(800);expect(service.balance()).toBe(75);
    service.resetSession();expect(service.wallet()).toBeNull();expect(service.balance()).toBe(0);
  });
  it('ignores an old account wallet request after another user signs in',()=>{
    let current={id:42,username:'first',role:'CUSTOMER'};
    auth={currentUser:()=>current} as unknown as AuthService;
    const service=new WalletService(http,toast,auth,{} as Injector),next=jasmine.createSpy('next');
    service.getWallet().subscribe(next);const pending=controller.expectOne(base+'/api/v1/wallet/me');
    current={id:77,username:'second',role:'CUSTOMER'};service.resetSession();
    pending.flush({id:1,userId:42,balance:900});
    expect(next).not.toHaveBeenCalled();expect(service.wallet()).toBeNull();expect(service.balance()).toBe(0);
  });
  it('ignores an old account top-up response after logout',()=>{
    const service=new WalletService(http,toast,auth,{} as Injector);
    service.topUp(50).subscribe(()=>fail('Obsolete response'));const pending=controller.expectOne(base+'/api/v1/wallet/top-up');
    service.resetSession();pending.flush({id:1,userId:42,balance:900});
    expect(service.wallet()).toBeNull();expect(toast.success).not.toHaveBeenCalled();
  });
  it('uses actual stock rather than active status for in-stock filters',()=>{
    const service=new ProductService(http);service.getFilteredProducts({inStockOnly:true}).subscribe(result=>expect(result.content.map(product=>product.id)).toEqual([2]));
    controller.expectOne(request=>request.url===base+'/api/v1/products').flush(page([{id:1,active:true,price:5,name:'No stock'},{id:2,active:true,price:5,name:'In stock'}]));
    controller.expectOne(base+'/api/v1/inventory/1').flush({availableStock:0});controller.expectOne(base+'/api/v1/inventory/2').flush({availableStock:7});
  });
  it('matches category aliases on both sides without hiding real catalog products',()=>{
    const service=new ProductService(http);
    const result=service.applyMockFiltersAndSort({category:'Electronics & Gadgets'},[
      {id:1,name:'Phone',description:'Phone',price:100,active:true,merchantId:2,categoryId:1,categoryName:'Electronics & Gadgets'},
      {id:2,name:'Shirt',description:'Shirt',price:50,active:true,merchantId:2,categoryId:2,categoryName:'Fashion & Apparel'}]);
    expect(result.content.map(product=>product.id)).toEqual([1]);
  });
  it('ignores an earlier cart load after a successful cart mutation',()=>{
    const service=new CartService(http,{} as Router,toast,auth,{getProductByIdSync:()=>undefined} as unknown as ProductService);
    const earlier=controller.expectOne(base+'/api/v1/cart');
    service.addItem(9,1).subscribe();
    controller.expectOne(base+'/api/v1/cart/items').flush({items:[{productId:9,quantity:1,totalPrice:5}],totalItems:1,totalAmount:5});
    earlier.flush({items:[],totalItems:0,totalAmount:0});
    expect(service.totalItems()).toBe(1);
    expect(service.subtotalAmount()).toBe(5);
  });
  it('does not restore another accounts cart after session reset',()=>{
    const service=new CartService(http,{} as Router,toast,auth,{} as ProductService);
    const earlier=controller.expectOne(base+'/api/v1/cart');
    service.resetLocalState();
    earlier.flush({items:[{productId:9,quantity:4,totalPrice:20}],totalItems:4,totalAmount:20});
    expect(service.cart()).toBeNull();
    expect(service.totalItems()).toBe(0);
  });
  it('uses actual review summaries when filtering by rating',()=>{
    const service=new ProductService(http);service.getFilteredProducts({minRating:4}).subscribe(result=>expect(result.content.map(product=>product.id)).toEqual([2]));
    controller.expectOne(request=>request.url===base+'/api/v1/products').flush(page([{id:1,active:true,price:5,name:'Unrated'},{id:2,active:true,price:5,name:'Rated'}]));
    controller.expectOne(base+'/api/v1/reviews/product/1/summary').flush({averageRating:0,totalReviews:0});controller.expectOne(base+'/api/v1/reviews/product/2/summary').flush({averageRating:4.5,totalReviews:12});
  });
  it('keeps empty recommendations empty and propagates an outage',()=>{
    const service=new RecommendationService(http,{} as ProductService,auth,{} as ReviewService);
    service.getTrending().subscribe(result=>expect(result).toEqual([]));controller.expectOne(request=>request.url.endsWith('/recommendations/trending')).flush([]);
    const error=jasmine.createSpy('error');service.getFrequentlyPurchasedTogether(9).subscribe({next:()=>fail('No fake co-purchases'),error});controller.expectOne(request=>request.url.endsWith('/product/9/frequently-purchased')).flush({},{status:503,statusText:'Unavailable'});expect(error).toHaveBeenCalled();
  });
  it('reports a failed cart load and removes the final unit through the server',()=>{
    const service=new CartService(http,{} as Router,toast,auth,{} as ProductService);
    controller.expectOne(base+'/api/v1/cart').flush({},{status:503,statusText:'Unavailable'});expect(service.loadError()).toContain('Unable');
    service.updateQuantity(9,0).subscribe();const request=controller.expectOne(base+'/api/v1/cart/items/9');expect(request.request.method).toBe('DELETE');request.flush({items:[],totalItems:0,totalAmount:0});
  });
});

describe('Customer product and notification actions',()=>{
  it('does not open checkout after Buy Now fails to add the product',()=>{
    const router=jasmine.createSpyObj('router',['navigate']),cart=jasmine.createSpyObj('cart',['addItem']);cart.addItem.and.returnValue(throwError(()=>new Error('Stock changed')));
    const auth={isAuthenticated:()=>true,userRole:()=> 'CUSTOMER'} as AuthService;
    const component=new ProductDetailComponent({} as ActivatedRoute,router,{} as ProductService,cart,{} as OrderService,{} as ReviewService,{} as InventoryService,{} as RecommendationService,auth,{} as ToastService,new FormBuilder(),{} as DialogService);
    component.productId=9;component.product.set({id:9,merchantId:3,price:5,name:'Product',description:'Description',categoryId:1,active:true});component.availableStock.set(2);component.buyNow();expect(component.isBuyingNow).toBeFalse();expect(router.navigate).not.toHaveBeenCalled();
  });
  it('shows the full review summary instead of calculating rating from one page',()=>{
    const component=new ProductDetailComponent({} as ActivatedRoute,{} as Router,{} as ProductService,{} as CartService,{} as OrderService,{} as ReviewService,{} as InventoryService,{} as RecommendationService,{} as AuthService,{} as ToastService,new FormBuilder(),{} as DialogService);
    component.reviews.set([review]);component.reviewSummary.set({productId:9,averageRating:3.8,totalReviews:41});expect(component.computedRating).toBe(3.8);expect(component.totalRatingsCount).toBe(41);
  });
  it('ignores an earlier inbox page after a newer filter is selected',()=>{
    const first=new Subject<any>(),second=new Subject<any>(),service=jasmine.createSpyObj('notifications',['getMyNotifications']);service.getMyNotifications.and.returnValues(first,second);
    const component=new NotificationsComponent(service,{} as AuthService);component.loadNotifications(0);component.setFilter('ORDER');second.next(page([{id:2}]));first.next(page([{id:1}]));expect(component.notifications().map(item=>item.id)).toEqual([2]);component.ngOnDestroy();
  });
  it('polls the actual inbox and stops on destroy',fakeAsync(()=>{
    const service=jasmine.createSpyObj('notifications',['getMyNotifications']);service.getMyNotifications.and.returnValue(of(page()));const component=new NotificationsComponent(service,{} as AuthService);component.ngOnInit();tick(30000);expect(service.getMyNotifications).toHaveBeenCalledTimes(2);component.ngOnDestroy();tick(30000);expect(service.getMyNotifications).toHaveBeenCalledTimes(2);
  }));
  it('serializes mark-all actions until the server confirms',()=>{
    const pending=new Subject<void>(),service=jasmine.createSpyObj('notifications',['markAllAsRead','getMyNotifications']);service.markAllAsRead.and.returnValue(pending);service.getMyNotifications.and.returnValue(of(page()));const component=new NotificationsComponent(service,{} as AuthService);component.markAllAsRead();component.markAllAsRead();expect(service.markAllAsRead).toHaveBeenCalledTimes(1);pending.error(new Error('Unavailable'));expect(component.isMarkingAll()).toBeFalse();expect(component.loadError()).toContain('Unable');
  });
  it('calculates receipt delivery charges from the saved order total',()=>{
    const component=new InvoiceModalComponent({} as ToastService);const order={totalAmount:215,items:[{quantity:2,unitPrice:75,totalPrice:150}]} as OrderDto;expect(component.getItemsSubtotal(order)).toBe(150);expect(component.getDeliveryFee(order)).toBe(65);
  });
});
