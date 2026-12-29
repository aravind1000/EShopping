import { FormBuilder } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { ProductDto } from '../../../core/models/product.models';
import { ProductService } from '../../../core/services/product.service';
import { ToastService } from '../../../core/services/toast.service';
import { MerchantProductFormComponent } from './merchant-product-form.component';

const merchant = { id: 22, role: 'MERCHANT', assignedCategoryId: 7, assignedCategoryName: 'Garden' };
const product: ProductDto = { id: 3, merchantId: 22, name: 'Garden lamp', description: 'Outdoor garden lamp', price: 25,
  categoryId: 7, active: false, imageUrl: 'https://example.test/primary.jpg',
  specifications: { Material: 'Steel', galleryImages: JSON.stringify(['https://example.test/primary.jpg', 'https://example.test/second.jpg']) } };

describe('Merchant product form', () => {
  let products: jasmine.SpyObj<ProductService>;
  let toast: jasmine.SpyObj<ToastService>;
  let router: jasmine.SpyObj<Router>;
  let component: MerchantProductFormComponent;
  beforeEach(() => {
    products = jasmine.createSpyObj('ProductService', ['getAllCategories', 'getProductById', 'createProduct', 'updateProduct']);
    products.getAllCategories.and.returnValue(of([{ id: 7, name: 'Garden' }]));
    products.getProductById.and.returnValue(of(product));
    products.createProduct.and.returnValue(of(product));
    products.updateProduct.and.returnValue(of(product));
    toast = jasmine.createSpyObj('ToastService', ['success', 'error']);
    router = jasmine.createSpyObj('Router', ['navigate']);
  });
  function initialize(id?: number): void {
    const route = { snapshot: { params: id ? { id: String(id) } : {} } } as unknown as ActivatedRoute;
    component = new MerchantProductFormComponent(new FormBuilder(), products,
      { currentUser: () => merchant } as unknown as AuthService, toast, router, route);
    component.ngOnInit();
  }
  function validForm(): void {
    component.productForm.patchValue({ name: '  Garden lamp  ', description: '  Outdoor lamp  ', price: 25, initialStock: 4, active: false });
  }

  it('submits the assigned category, active state, and initial stock through one backend creation request', () => {
    initialize(); validForm(); component.onSubmit();
    expect(products.createProduct).toHaveBeenCalledOnceWith(jasmine.objectContaining({ name: 'Garden lamp', description: 'Outdoor lamp',
      categoryId: 7, initialStock: 4, active: false }));
    expect(router.navigate).toHaveBeenCalledWith(['/merchant/products']);
  });

  it('preserves the primary image and gallery on edit, and allows removing every image', () => {
    initialize(3);
    expect(component.uploadedImages).toEqual(['https://example.test/primary.jpg', 'https://example.test/second.jpg']);
    component.onSubmit();
    expect(products.updateProduct).toHaveBeenCalledWith(3, jasmine.objectContaining({ imageUrl: product.imageUrl,
      specifications: product.specifications }));
    component.onImagesChange([]); component.onPrimaryImageChange(''); component.onSubmit();
    expect(products.updateProduct.calls.mostRecent().args[1].imageUrl).toBe('');
    expect(products.updateProduct.calls.mostRecent().args[1].specifications).toEqual({ Material: 'Steel' });
  });

  it('rejects whitespace, fractional stock, and unfinished image uploads', () => {
    initialize(); validForm();
    component.productForm.patchValue({ name: '   ' }); component.onSubmit();
    component.productForm.patchValue({ name: 'Valid lamp', initialStock: 1.5 }); component.onSubmit();
    component.productForm.patchValue({ initialStock: 1 }); component.mediaReady = false; component.onSubmit();
    expect(products.createProduct).not.toHaveBeenCalled();
  });

  it('rejects duplicate specification names to prevent silent data loss', () => {
    initialize(); validForm(); component.addSpecRow('Size', 'Small'); component.addSpecRow('size', 'Large'); component.onSubmit();
    expect(products.createProduct).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalled();
  });

  it('rejects prices that would round on save and specification names exceeding the database limit', () => {
    initialize(); validForm();
    component.productForm.patchValue({ price: 19.999 }); component.onSubmit();
    expect(products.createProduct).not.toHaveBeenCalled();
    component.productForm.patchValue({ price: 19.99 });
    component.addSpecRow('x'.repeat(101), 'value'); component.onSubmit();
    expect(products.createProduct).not.toHaveBeenCalled();
    component.removeSpecRow(0); component.onSubmit();
    expect(products.createProduct).toHaveBeenCalledOnceWith(jasmine.objectContaining({ price: 19.99 }));
  });

  it('does not allow editing another merchant product', () => {
    products.getProductById.and.returnValue(of({ ...product, merchantId: 23 }));
    initialize(3); component.onSubmit();
    expect(component.loadError).toContain('own products');
    expect(products.updateProduct).not.toHaveBeenCalled();
  });

  it('keeps rejected saves on the form and prevents repeated saves while the request is pending', () => {
    initialize(); validForm();
    const pending = new Subject<ProductDto>(); products.createProduct.and.returnValue(pending);
    component.onSubmit(); component.onSubmit();
    expect(products.createProduct).toHaveBeenCalledTimes(1);
    pending.error({ error: { message: 'Inventory unavailable' } });
    expect(component.isSubmitting).toBeFalse();
    expect(router.navigate).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith('Inventory unavailable');
  });

  it('requires categories from the server and retries a failed load', () => {
    products.getAllCategories.and.returnValue(throwError(() => new Error('Offline')));
    initialize(); expect(component.loadError).toBeTruthy();
    expect(component.categories()).toEqual([]);
    products.getAllCategories.and.returnValue(of([{ id: 7, name: 'Garden' }]));
    component.loadData(); expect(component.loadError).toBe('');
  });
});
