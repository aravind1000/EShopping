import { Component, OnInit, OnDestroy, signal, computed } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, FormArray, ReactiveFormsModule, Validators, AbstractControl, ValidationErrors } from '@angular/forms';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { ProductService } from '../../../core/services/product.service';
import { AuthService } from '../../../core/auth/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { CategoryDto, ProductDto } from '../../../core/models/product.models';
import { ImageUploaderComponent } from '../../../shared/components/image-uploader/image-uploader.component';
import { forkJoin, of, Subject, takeUntil } from 'rxjs';

@Component({
  selector: 'app-merchant-product-form',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterModule, ImageUploaderComponent],
  template: `
    <div class="product-form-page">
      <div class="form-header">
        <div>
          <h2>{{ isEditMode ? 'Edit Product Listing' : 'Create New Product Listing' }}</h2>
          <p>Manage product information, images, pricing, and availability</p>
        </div>
        <a routerLink="/merchant/products" class="btn btn-secondary">&larr; Back to Catalog</a>
      </div>

      <p *ngIf="isLoading" role="status">Loading product details...</p>
      <div *ngIf="loadError" class="alert alert-danger" role="alert">
        {{ loadError }} <button type="button" class="btn btn-secondary btn-sm" (click)="loadData()">Retry</button>
      </div>
      <form *ngIf="!isLoading && !loadError" [formGroup]="productForm" (ngSubmit)="onSubmit()" class="product-form-grid">
        <!-- Main Form Column -->
        <div class="form-main-col">
          <div class="card form-section-card">
            <h3>General Information</h3>

            <div class="form-group">
              <label class="form-label" for="name">Product Name *</label>
              <input
                id="name"
                type="text"
                formControlName="name"
                placeholder="e.g. Wireless Noise Cancelling Over-Ear Headphones"
                class="form-control"
              />
              <small class="text-danger" *ngIf="productForm.get('name')?.touched && productForm.get('name')?.invalid">Enter a product name of 2 to 150 characters.</small>
            </div>

            <div class="form-group">
              <label class="form-label" for="description">Detailed Description *</label>
              <textarea
                id="description"
                rows="5"
                formControlName="description"
                placeholder="Describe features, battery life, material, dimensions, package contents..."
                class="form-control"
              ></textarea>
              <small class="text-danger" *ngIf="productForm.get('description')?.touched && productForm.get('description')?.invalid">Enter a description up to 2000 characters.</small>
            </div>
          </div>

          <!-- Cloudinary Multi-Image Uploader Section -->
          <div class="card form-section-card">
            <h3>Product Images</h3>
            <p class="section-subtext">Upload multiple images. Click "Make Primary" to select the main catalog thumbnail.</p>

            <app-image-uploader
              folder="eshopping-zone/products"
              [initialImages]="existingImages"
              (imagesChange)="onImagesChange($event)"
              (primaryImageChange)="onPrimaryImageChange($event)"
              (readyChange)="mediaReady = $event"
            ></app-image-uploader>
          </div>

          <!-- Dynamic Specifications Builder -->
          <div class="card form-section-card">
            <div class="specs-header">
              <h3>Technical Specifications</h3>
              <button type="button" class="btn btn-secondary btn-sm" (click)="addSpecRow()">
                <i class="bi bi-plus-lg me-1"></i> Add Specification
              </button>
            </div>

            <div formArrayName="specificationsArray" class="specs-builder-list">
              <div
                *ngFor="let spec of specsArray.controls; let i = index"
                [formGroupName]="i"
                class="spec-builder-row"
              >
                <input type="text" formControlName="key" placeholder="Key (e.g. Battery Life)" class="form-control" />
                <input type="text" formControlName="value" placeholder="Value (e.g. 40 Hours)" class="form-control" />
                <button type="button" class="btn btn-danger btn-sm" aria-label="Remove specification" (click)="removeSpecRow(i)"><i class="bi bi-trash"></i></button>
              </div>
              <small class="text-danger" *ngIf="specsArray.touched && specsArray.invalid">Each specification needs a name of up to 100 characters and a value.</small>
            </div>
          </div>
        </div>

        <!-- Sidebar Options Column -->
        <div class="form-sidebar-col">
          <div class="card form-section-card">
            <h3>Pricing & Category</h3>

            <div class="form-group">
              <label class="form-label" for="price">Price (&#8377; INR) *</label>
              <input
                id="price"
                type="number"
                step="0.01"
                formControlName="price"
                placeholder="0.00"
                class="form-control"
              />
              <small class="text-danger" *ngIf="productForm.get('price')?.touched && productForm.get('price')?.invalid">Enter a positive price with at most 2 decimal places.</small>
            </div>

            <div class="form-group">
              <label class="form-label" for="categoryId">Category *</label>
              <div *ngIf="isMerchantLocked()" class="merchant-lock-badge">
                <span class="lock-icon"><i class="bi bi-lock-fill"></i></span>
                <div>
                  <strong>Assigned: {{ assignedCategoryName() }}</strong>
                  <small class="d-block">Your merchant account is authorized for this category</small>
                </div>
              </div>
              <select
                id="categoryId"
                formControlName="categoryId"
                class="form-select"
              >
                <option value="">Select Category</option>
                <option *ngFor="let cat of displayedCategories()" [ngValue]="cat.id">
                  {{ cat.name }}
                </option>
              </select>
            </div>

            <div class="form-group" *ngIf="!isEditMode">
              <label class="form-label" for="initialStock">Initial Stock Quantity</label>
              <input
                id="initialStock"
                type="number"
                formControlName="initialStock"
                placeholder="0"
                min="0" step="1"
                class="form-control"
              />
              <small class="text-danger" *ngIf="productForm.get('initialStock')?.touched && productForm.get('initialStock')?.invalid">Enter a whole quantity from 0 to 2147483647.</small>
            </div>

            <div class="form-group">
              <label class="checkbox-label">
                <input type="checkbox" formControlName="active" />
                <span>Publish as Active Listing</span>
              </label>
            </div>

            <p *ngIf="!mediaReady" role="status">Finish or remove pending and failed image uploads before saving.</p>
            <button type="submit" class="btn btn-accent btn-lg submit-btn" [disabled]="productForm.invalid || isSubmitting || !mediaReady">
              <span *ngIf="!isSubmitting"><i class="bi bi-check-circle-fill me-1"></i> {{ isEditMode ? 'Update Product Listing' : 'Publish Product' }}</span>
              <span *ngIf="isSubmitting">Saving Product...</span>
            </button>
          </div>
        </div>
      </form>
    </div>
  `,
  styles: [`
    .product-form-page { display: flex; flex-direction: column; gap: 2rem; }
    .form-header { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 1rem; }
    .form-header h2 { font-size: 1.85rem; font-weight: 800; }

    .product-form-grid {
      display: grid;
      grid-template-columns: 1fr 340px;
      gap: 2rem;
      align-items: flex-start;
    }
    .form-main-col { display: flex; flex-direction: column; gap: 1.5rem; }
    .form-sidebar-col { display: flex; flex-direction: column; gap: 1.5rem; }

    .form-section-card {
      padding: 1.75rem;
      background: #ffffff;
      border: 1px solid var(--border-subtle);
    }
    .form-section-card h3 { font-size: 1.15rem; font-weight: 700; margin-bottom: 0.25rem; }
    .section-subtext { font-size: 0.8125rem; color: var(--text-muted); margin-bottom: 1.25rem; }

    .specs-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 1rem; }
    .specs-builder-list { display: flex; flex-direction: column; gap: 0.75rem; }
    .spec-builder-row { display: grid; grid-template-columns: 1fr 1fr 40px; gap: 0.5rem; align-items: center; }

    .merchant-lock-badge {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      background: #f0fdf4;
      border: 1px solid #86efac;
      padding: 0.5rem 0.75rem;
      border-radius: 8px;
      margin-bottom: 0.5rem;
      font-size: 0.8rem;
      color: #166534;
    }
    .lock-icon { font-size: 1rem; }

    .checkbox-label {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      font-weight: 600;
      font-size: 0.9rem;
      cursor: pointer;
    }
    .submit-btn { width: 100%; margin-top: 1rem; }

    @media (max-width: 900px) {
      .product-form-grid { grid-template-columns: 1fr; }
    }
  `]
})
export class MerchantProductFormComponent implements OnInit, OnDestroy {
  private readonly destroyed = new Subject<void>();
  productForm!: FormGroup;
  isEditMode = false;
  productId?: number;
  categories = signal<CategoryDto[]>([]);
  isSubmitting = false;
  isLoading = false;
  loadError = '';
  mediaReady = true;
  uploadedImages: string[] = [];
  primaryImage = '';
  existingImages: string[] = [];

  isMerchantLocked = computed(() => this.authService.currentUser()?.role === 'MERCHANT'
    && !!this.authService.currentUser()?.assignedCategoryId);
  assignedCategoryName = computed(() => this.authService.currentUser()?.assignedCategoryName || 'Assigned Category');
  displayedCategories = computed(() => this.isMerchantLocked()
    ? this.categories().filter(category => category.id === Number(this.authService.currentUser()?.assignedCategoryId))
    : this.categories());

  constructor(private fb: FormBuilder, private productService: ProductService,
    private authService: AuthService, private toast: ToastService,
    private router: Router, private route: ActivatedRoute) {}

  ngOnInit(): void {
    const user = this.authService.currentUser();
    this.productForm = this.fb.group({
      name: ['', [Validators.required, trimmedText(2), Validators.maxLength(150)]],
      description: ['', [Validators.required, trimmedText(1), Validators.maxLength(2000)]],
      price: ['', [Validators.required, Validators.min(0.01), validPrice]],
      categoryId: [{ value: this.isMerchantLocked() ? Number(user?.assignedCategoryId) : '', disabled: this.isMerchantLocked() }, Validators.required],
      initialStock: [0, [Validators.required, wholeQuantity]],
      active: [true],
      specificationsArray: this.fb.array([])
    });
    const id = this.route.snapshot.paramMap?.get('id') ?? this.route.snapshot.params['id'];
    if (id != null) {
      this.isEditMode = true;
      this.productId = Number(id);
      if (!Number.isSafeInteger(this.productId) || this.productId <= 0) {
        this.loadError = 'Invalid product ID. Return to the catalog and choose a product.';
        return;
      }
    }
    this.loadData();
  }

  loadData(): void {
    if (this.isEditMode && (!this.productId || !Number.isSafeInteger(this.productId))) return;
    this.isLoading = true;
    this.loadError = '';
    forkJoin({ categories: this.productService.getAllCategories(),
      product: this.isEditMode ? this.productService.getProductById(this.productId!) : of(null) }).pipe(takeUntil(this.destroyed)).subscribe({
      next: ({ categories, product }) => {
        this.categories.set(categories);
        if (!this.displayedCategories().length) {
          this.loadError = 'No authorized product category is available. Ask an administrator to check your category assignment.';
        }
        if (product) this.populateProduct(product);
        this.isLoading = false;
      },
      error: error => {
        this.isLoading = false;
        this.loadError = error?.error?.message || 'Could not load product details and categories. Please try again.';
      }
    });
  }

  ngOnDestroy(): void { this.destroyed.next(); this.destroyed.complete(); }

  get specsArray(): FormArray { return this.productForm.get('specificationsArray') as FormArray; }
  addSpecRow(key = '', value = ''): void {
    this.specsArray.push(this.fb.group({ key: [key, [Validators.required, trimmedText(1), Validators.maxLength(100)]], value: [value, [Validators.required, trimmedText(1)]] }));
  }
  removeSpecRow(index: number): void { this.specsArray.removeAt(index); }

  private populateProduct(product: ProductDto): void {
    const user = this.authService.currentUser();
    if (user?.role === 'MERCHANT' && product.merchantId !== user.id) {
      this.loadError = 'You can only edit your own products.';
      return;
    }
    this.productForm.patchValue({ name: product.name, description: product.description,
      price: product.price, categoryId: this.isMerchantLocked() ? Number(user?.assignedCategoryId) : product.categoryId, active: product.active });
    this.specsArray.clear();
    const specs = product.specifications || {};
    Object.entries(specs).filter(([key]) => key !== 'galleryImages').forEach(([key, value]) => this.addSpecRow(key, value));
    let gallery: string[] = [];
    try {
      const parsed = JSON.parse(specs['galleryImages'] || '[]');
      if (Array.isArray(parsed)) gallery = parsed.filter(url => typeof url === 'string' && /^https?:\/\//.test(url));
    } catch { /* Keep the persisted primary image when legacy gallery data is malformed. */ }
    this.existingImages = [...new Set([product.imageUrl || '', ...gallery].filter(Boolean))];
    this.uploadedImages = [...this.existingImages];
    this.primaryImage = product.imageUrl || this.existingImages[0] || '';
  }

  onImagesChange(urls: string[]): void { this.uploadedImages = urls; }
  onPrimaryImageChange(url: string): void { this.primaryImage = url; }

  onSubmit(): void {
    if (this.isSubmitting || this.isLoading || this.loadError) return;
    if (this.productForm.invalid || !this.mediaReady) {
      this.productForm.markAllAsTouched();
      this.toast.error('Complete the required fields and image uploads before saving.');
      return;
    }
    const specifications: Record<string, string> = {};
    const keys = new Set<string>();
    for (const control of this.specsArray.controls) {
      const key = control.value.key.trim();
      if (key.toLowerCase() === 'galleryimages' || keys.has(key.toLowerCase())) {
        this.toast.error('Specification names must be unique. The name galleryImages is reserved for product images.');
        return;
      }
      keys.add(key.toLowerCase());
      specifications[key] = control.value.value.trim();
    }
    if (this.uploadedImages.length > 1) specifications['galleryImages'] = JSON.stringify(this.uploadedImages);
    const values = this.productForm.getRawValue();
    const categoryId = Number(values.categoryId);
    if (!this.displayedCategories().some(category => category.id === categoryId)) {
      this.toast.error('Select an authorized category.');
      return;
    }
    const payload = { name: values.name.trim(), description: values.description.trim(), price: Number(values.price),
      categoryId, imageUrl: this.primaryImage || this.uploadedImages[0] || '', specifications,
      active: !!values.active, initialStock: Number(values.initialStock) };
    this.isSubmitting = true;
    const request = this.isEditMode ? this.productService.updateProduct(this.productId!, payload)
      : this.productService.createProduct(payload);
    request.pipe(takeUntil(this.destroyed)).subscribe({
      next: () => {
        this.isSubmitting = false;
        this.toast.success(this.isEditMode ? 'Product updated successfully.' : 'Product and initial inventory created successfully.');
        this.router.navigate(['/merchant/products']);
      },
      error: error => {
        this.isSubmitting = false;
        this.toast.error(error?.error?.message || 'Could not save your product. Please try again.');
      }
    });
  }
}

function trimmedText(minimum: number) {
  return (control: AbstractControl): ValidationErrors | null => typeof control.value === 'string'
    && control.value.trim().length >= minimum ? null : { trimmedText: true };
}
function validPrice(control: AbstractControl): ValidationErrors | null {
  return Number.isFinite(Number(control.value)) && /^\d{1,17}(?:\.\d{1,2})?$/.test(String(control.value))
    ? null : { validPrice: true };
}
function wholeQuantity(control: AbstractControl): ValidationErrors | null {
  return typeof control.value === 'number' && Number.isInteger(control.value) && control.value >= 0
    && control.value <= 2147483647 ? null : { wholeQuantity: true };
}
