import { provideHttpClient, HttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { ProductService } from './product.service';
import { InventoryService } from './inventory.service';
import { ProductDto } from '../models/product.models';

const product: ProductDto = { id: 3, merchantId: 2, name: 'Original', description: 'Description',
  price: 20, categoryId: 1, categoryName: 'Electronics & Gadgets', active: false };
const productUrl = `${environment.apiBaseUrl}/api/v1/products`;

function page(content: ProductDto[], number = 0, totalPages = 1) {
  return { content, number, totalPages, totalElements: content.length, last: number === totalPages - 1 };
}

describe('Server-authoritative merchant catalog', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let service: ProductService;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
    service = new ProductService(http);
  });
  afterEach(() => controller.verify());

  it('loads owned inactive products from the merchant endpoint without a client supplied identity', () => {
    let products: ProductDto[] = [];
    service.getMerchantProducts(1, 15, 99, 8, 'Other', '  original  ').subscribe(result => products = result.content);
    const request = controller.expectOne(req => req.url === `${productUrl}/merchant`);
    expect(request.request.params.get('query')).toBe('original');
    expect(request.request.params.get('page')).toBe('1');
    expect(request.request.params.has('merchantId')).toBeFalse();
    request.flush(page([product], 1, 2));
    expect(products).toEqual([product]);
    expect(service.getProductByIdSync(3)).toEqual(product);
  });

  it('does not hide small valid IDs or old category names and fetches later backend pages', () => {
    let products: ProductDto[] = [];
    service.fetchBackendProducts().subscribe(result => products = result);
    controller.expectOne(req => req.params.get('page') === '0').flush(page([{ ...product, active: true }], 0, 2));
    controller.expectOne(req => req.params.get('page') === '1').flush(page([{ ...product, id: 4, active: true }], 1, 2));
    expect(products.map(item => item.id)).toEqual([3, 4]);
  });

  it('does not create a pretend product when the server rejects creation', () => {
    const error = jasmine.createSpy('error');
    service.createProduct({ name: 'New', description: 'New description', price: 12, categoryId: 1, initialStock: 4, active: false }).subscribe({
      next: () => fail('Rejected products must not succeed locally'), error
    });
    const request = controller.expectOne(productUrl);
    expect(request.request.body.initialStock).toBe(4);
    expect(request.request.body.active).toBeFalse();
    request.flush({ message: 'Inventory unavailable' }, { status: 503, statusText: 'Unavailable' });
    expect(error).toHaveBeenCalled();
    expect(service.getStoredProducts()).toEqual([]);
  });

  it('keeps a listing unchanged when status, update, and delete are rejected', () => {
    service.getProductById(3).subscribe();
    controller.expectOne(`${productUrl}/3`).flush(product);
    service.updateProductStatus(3, true).subscribe({ error: () => {} });
    controller.expectOne(`${productUrl}/3/status?active=true`).flush({}, { status: 403, statusText: 'Forbidden' });
    service.updateProduct(3, { name: 'Changed' }).subscribe({ error: () => {} });
    controller.expectOne(`${productUrl}/3`).flush({}, { status: 500, statusText: 'Failure' });
    service.deleteProduct(3).subscribe({ error: () => {} });
    controller.expectOne(`${productUrl}/3`).flush({}, { status: 409, statusText: 'Conflict' });
    expect(service.getProductByIdSync(3)).toEqual(product);
  });

  it('propagates missing product and category failures rather than returning a substitute', () => {
    const error = jasmine.createSpy('error');
    service.getProductById(1000).subscribe({ next: () => fail('No fallback product'), error });
    controller.expectOne(`${productUrl}/1000`).flush({}, { status: 404, statusText: 'Not Found' });
    service.getAllCategories().subscribe({ next: () => fail('No fallback categories'), error });
    controller.expectOne(`${productUrl}/categories`).flush({}, { status: 503, statusText: 'Unavailable' });
    expect(error).toHaveBeenCalledTimes(2);
  });

  it('updates the exact available stock quantity without posting an additive alias', () => {
    const inventory = new InventoryService(http);
    inventory.updateStock(3, 0).subscribe();
    const request = controller.expectOne(`${environment.apiBaseUrl}/api/v1/inventory/stock-update`);
    expect(request.request.body).toEqual({ productId: 3, availableStock: 0 });
    request.flush({ productId: 3, availableStock: 0, reservedStock: 2, soldStock: 3 });
  });
});
