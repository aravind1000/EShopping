import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { EMPTY, Observable, Subject, expand, map, reduce, tap, from, mergeMap, forkJoin, of, switchMap, toArray } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ProductDto, CategoryDto, ProductCreateRequest, ProductUpdateRequest } from '../models/product.models';
import { Page } from '../models/api-response.models';

export interface ProductFilterCriteria {
  page?: number;
  size?: number;
  sort?: string;
  category?: string | null;
  query?: string | null;
  minPrice?: number | null;
  maxPrice?: number | null;
  minRating?: number | null;
  inStockOnly?: boolean;
  subcategory?: string | null;
}

@Injectable({ providedIn: 'root' })
export class ProductService {
  private readonly baseUrl = `${environment.apiBaseUrl}/api/v1/products`;
  private readonly snapshots = new Map<number, ProductDto>();
  private readonly productsChangedSubject = new Subject<ProductDto[]>();
  readonly productsChanged$ = this.productsChangedSubject.asObservable();

  constructor(private http: HttpClient) {}

  // Snapshots help existing synchronous display callers. Failed requests never become local success.
  getStoredProducts(): ProductDto[] { return Array.from(this.snapshots.values()); }
  getActiveProducts(): ProductDto[] { return this.getStoredProducts().filter(product => product.active); }
  getProductByIdSync(id: number): ProductDto | undefined { return this.snapshots.get(Number(id)); }
  isRealMerchantProduct(product: ProductDto): boolean { return !!product && Number.isFinite(product.id); }

  fetchBackendProducts(_force = false): Observable<ProductDto[]> {
    const loadPage = (page: number) => this.http.get<Page<ProductDto>>(this.baseUrl, {
      params: new HttpParams().set('page', page).set('size', 200).set('sort', 'id,asc')
    });
    return loadPage(0).pipe(
      expand(page => !page.last && page.number + 1 < page.totalPages ? loadPage(page.number + 1) : EMPTY),
      reduce((products, page) => products.concat(page.content), [] as ProductDto[]),
      tap(products => {
        this.snapshots.clear();
        products.forEach(product => this.snapshots.set(product.id, product));
      })
    );
  }

  getAllProducts(page = 0, size = 12, sort?: string, filters?: Partial<ProductFilterCriteria>): Observable<Page<ProductDto>> {
    return this.getFilteredProducts({ page, size, sort: sort || 'createdAt,desc', ...filters });
  }

  getAdminProducts(page = 0, size = 15, query?: string): Observable<Page<ProductDto>> {
    let params = new HttpParams().set('page', page).set('size', size).set('sort', 'createdAt,desc');
    if (query?.trim()) params = params.set('query', query.trim());
    return this.http.get<Page<ProductDto>>(`${this.baseUrl}/admin`, { params });
  }

  getMerchantProducts(page = 0, size = 15, _merchantId?: number | null,
    _assignedCategoryId?: number | null, _assignedCategoryName?: string | null, query?: string): Observable<Page<ProductDto>> {
    let params = new HttpParams().set('page', page).set('size', size).set('sort', 'createdAt,desc');
    if (query?.trim()) params = params.set('query', query.trim());
    // Ownership and category authorization come from the authenticated server identity.
    return this.http.get<Page<ProductDto>>(`${this.baseUrl}/merchant`, { params }).pipe(
      tap(result => result.content.forEach(product => this.snapshots.set(product.id, product)))
    );
  }

  getProductById(id: number): Observable<ProductDto> {
    return this.http.get<ProductDto>(`${this.baseUrl}/${id}`).pipe(tap(product => this.snapshots.set(product.id, product)));
  }

  searchProducts(query: string, page = 0, size = 12, sort?: string, filters?: Partial<ProductFilterCriteria>): Observable<Page<ProductDto>> {
    return this.getFilteredProducts({ page, size, sort, query, ...filters });
  }

  getProductsByCategory(category: string, page = 0, size = 12, sort?: string, filters?: Partial<ProductFilterCriteria>): Observable<Page<ProductDto>> {
    return this.getFilteredProducts({ page, size, sort, category, ...filters });
  }

  getFilteredProducts(criteria: ProductFilterCriteria): Observable<Page<ProductDto>> {
    const needsRatings = criteria.minRating != null || criteria.sort?.startsWith('rating');
    return this.fetchBackendProducts().pipe(
      switchMap(products => !products.length || (!criteria.inStockOnly && !needsRatings) ? of(products) : from(products).pipe(
        mergeMap(product => forkJoin({
          inventory: criteria.inStockOnly ? this.http.get<{availableStock: number}>(`${environment.apiBaseUrl}/api/v1/inventory/${product.id}`) : of(null),
          summary: needsRatings ? this.http.get<{averageRating: number; totalReviews: number}>(`${environment.apiBaseUrl}/api/v1/reviews/product/${product.id}/summary`) : of(null)
        }).pipe(map(({inventory, summary}) => ({...product,
          ...(inventory ? {availableStock: inventory.availableStock} : {}),
          ...(summary ? {rating: summary.averageRating, ratingCount: summary.totalReviews} : {})
        }))), 8), toArray()
      )),
      map(products => this.applyMockFiltersAndSort(criteria, products))
    );
  }

  getAllCategories(): Observable<CategoryDto[]> { return this.http.get<CategoryDto[]>(`${this.baseUrl}/categories`); }
  createCategory(category: CategoryDto): Observable<CategoryDto> { return this.http.post<CategoryDto>(`${this.baseUrl}/categories`, category); }
  updateCategory(id: number, category: Partial<CategoryDto>): Observable<CategoryDto> {
    return this.http.put<CategoryDto>(`${this.baseUrl}/categories/${id}`, category);
  }
  deleteCategory(id: number): Observable<void> { return this.http.delete<void>(`${this.baseUrl}/categories/${id}`); }

  createProduct(request: ProductCreateRequest, _merchantId?: number): Observable<ProductDto> {
    return this.http.post<ProductDto>(this.baseUrl, request).pipe(tap(product => this.rememberChange(product)));
  }
  updateProduct(id: number, request: ProductUpdateRequest): Observable<ProductDto> {
    return this.http.put<ProductDto>(`${this.baseUrl}/${id}`, request).pipe(tap(product => this.rememberChange(product)));
  }
  updateProductStatus(id: number, active: boolean): Observable<ProductDto> {
    return this.http.patch<ProductDto>(`${this.baseUrl}/${id}/status`, null, { params: { active: String(active) } })
      .pipe(tap(product => this.rememberChange(product)));
  }
  deleteProduct(id: number): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/${id}`).pipe(tap(() => {
      this.snapshots.delete(id);
      this.productsChangedSubject.next(this.getActiveProducts());
    }));
  }
  updateProductRating(id: number, rating: number, ratingCount: number): void {
    const product = this.snapshots.get(id);
    if (product) this.snapshots.set(id, { ...product, rating, ratingCount });
  }
  private rememberChange(product: ProductDto): void {
    this.snapshots.set(product.id, product);
    this.productsChangedSubject.next(this.getActiveProducts());
  }

  // Retained public filter interface; the pool contains only products actually returned by the API.
  applyMockFiltersAndSort(criteria: ProductFilterCriteria, pool = this.getStoredProducts()): Page<ProductDto> {
    let products = [...pool];
    let category = criteria.category?.trim().toLowerCase();
    const aliases: Record<string, string> = { 'home & kitchen': 'kitchen & dining', 'home & furniture': 'home & living',
      'electronics & gadgets': 'electronics', 'fashion & apparel': 'fashion', 'beauty & toys': 'beauty & personal care' };
    if (category && category !== 'all') {
      category = aliases[category] || category;
      products = products.filter(product => {
        const rawCategory = product.categoryName?.trim().toLowerCase();
        const productCategory = rawCategory ? aliases[rawCategory] || rawCategory : rawCategory;
        return productCategory === category || String(product.categoryId) === category
          || (category === 'mobiles' && productCategory === 'electronics' && /phone|mobile/i.test(product.name));
      });
    }
    const tokens = criteria.query?.trim().toLowerCase().split(/\s+/).filter(Boolean) || [];
    if (tokens.length) products = products.filter(product => {
      const text = `${product.name} ${product.description} ${product.categoryName || ''}`.toLowerCase();
      return tokens.every(token => text.includes(token));
    });
    if (criteria.minPrice != null) products = products.filter(product => Number(product.price) >= Number(criteria.minPrice));
    if (criteria.maxPrice != null) products = products.filter(product => Number(product.price) <= Number(criteria.maxPrice));
    if (criteria.minRating != null) products = products.filter(product => (product.rating || 0) >= criteria.minRating!);
    if (criteria.inStockOnly) products = products.filter(product => product.active && (product.availableStock ?? 0) > 0);
    if (criteria.subcategory) {
      const selected = criteria.subcategory.toLowerCase();
      products = products.filter(product => {
        const subcategory = (product.specifications?.['Subcategory'] || '').toLowerCase();
        if (subcategory) return subcategory === selected;
        const text = (product.name + ' ' + product.description).toLowerCase();
        const keywords: Record<string, RegExp> = {'fresh produce': /apple|tomato|fresh|orchard/,'dairy & eggs': /milk|egg|dairy/,'rice, atta & grains': /rice|atta|basmati|wheat/,'cooking oils & ghee': /oil|ghee|sunflower/,'snacks & beverages': /tea|chips|chai|snack|beverage/};
        return keywords[selected]?.test(text) || false;
      });
    }
    const [field, direction] = (criteria.sort || 'createdAt,desc').split(',');
    const multiplier = direction === 'asc' ? 1 : -1;
    products.sort((a, b) => {
      if (field === 'price') return multiplier * (Number(a.price) - Number(b.price));
      if (field === 'name') return multiplier * a.name.localeCompare(b.name);
      if (field === 'rating') return multiplier * ((a.rating || 0) - (b.rating || 0));
      return multiplier * ((a.createdAt ? Date.parse(a.createdAt) : a.id) - (b.createdAt ? Date.parse(b.createdAt) : b.id));
    });
    const page = Math.max(0, criteria.page || 0);
    const size = Math.max(1, criteria.size || 12);
    const offset = page * size;
    const content = products.slice(offset, offset + size);
    const totalPages = Math.ceil(products.length / size);
    const sort = { empty: false, sorted: true, unsorted: false };
    return { content, pageable: { pageNumber: page, pageSize: size, sort, offset, paged: true, unpaged: false },
      totalPages, totalElements: products.length, last: page >= totalPages - 1, size, number: page, sort,
      numberOfElements: content.length, first: page === 0, empty: content.length === 0 };
  }
}
