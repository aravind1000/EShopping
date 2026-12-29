import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, tap, catchError, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ReviewDto, ProductReviewSummaryDto, ReviewCreateRequest, ReviewUpdateRequest } from '../models/review.models';
import { Page } from '../models/api-response.models';
import { ToastService } from './toast.service';
import { AuthService } from '../auth/auth.service';

@Injectable({ providedIn: 'root' })
export class ReviewService {
  private readonly baseUrl = `${environment.apiBaseUrl}/api/v1/reviews`;
  private reviews = new Map<number, ReviewDto[]>();
  private summaries = new Map<number, ProductReviewSummaryDto>();
  constructor(private http: HttpClient, private toast: ToastService, private authService: AuthService) {
    localStorage.removeItem('esz_product_reviews');
  }
  getStoredReviews(): ReviewDto[] { return [...this.reviews.values()].flat(); }
  getRatingForProductSync(productId: number): { averageRating: number; totalReviews: number } {
    const summary = this.summaries.get(Number(productId));
    return { averageRating: summary?.averageRating ?? 0, totalReviews: summary?.totalReviews ?? 0 };
  }
  hasUserReviewed(productId: number, customerId?: number): boolean {
    const id = customerId ?? this.authService.currentUser()?.id;
    return id != null && (this.reviews.get(Number(productId)) || []).some(review => review.customerId === id);
  }
  getProductReviews(productId: number, page = 0, size = 10): Observable<Page<ReviewDto>> {
    return this.http.get<Page<ReviewDto>>(`${this.baseUrl}/product/${productId}`, {
      params: new HttpParams().set('page', page).set('size', size).set('sort', 'createdAt,desc')
    }).pipe(tap(result => {
      const previous = page === 0 ? [] : this.reviews.get(productId) || [];
      this.reviews.set(productId, [...previous.filter(old => !result.content.some(review => review.id === old.id)), ...result.content]);
    }));
  }
  getProductSummary(productId: number): Observable<ProductReviewSummaryDto> {
    return this.http.get<ProductReviewSummaryDto>(`${this.baseUrl}/product/${productId}/summary`).pipe(tap(summary => this.summaries.set(productId, summary)));
  }
  createReview(productIdOrRequest: number | ReviewCreateRequest, maybeRequest?: ReviewCreateRequest): Observable<ReviewDto> {
    const request = typeof productIdOrRequest === 'number' ? { ...maybeRequest!, productId: productIdOrRequest } : productIdOrRequest;
    return this.http.post<ReviewDto>(this.baseUrl, request).pipe(
      tap(review => { this.store(review); this.toast.success('Your review has been published.'); }),
      catchError(error => this.failure(error, 'Unable to publish your review. Please retry.'))
    );
  }
  updateReview(id: number, request: ReviewUpdateRequest): Observable<ReviewDto> {
    return this.http.put<ReviewDto>(`${this.baseUrl}/${id}`, request).pipe(
      tap(review => { this.store(review); this.toast.success('Review updated.'); }),
      catchError(error => this.failure(error, 'Unable to update your review. Please retry.'))
    );
  }
  deleteReview(id: number): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/${id}`).pipe(tap(() => {
      this.reviews.forEach((reviews, productId) => this.reviews.set(productId, reviews.filter(review => review.id !== id)));
      this.toast.info('Review deleted.');
    }), catchError(error => this.failure(error, 'Unable to delete your review. Please retry.')));
  }
  private store(review: ReviewDto): void {
    this.reviews.set(review.productId, [review, ...(this.reviews.get(review.productId) || []).filter(item => item.id !== review.id)]);
  }
  private failure(error: any, fallback: string): Observable<never> {
    this.toast.error(error?.error?.message || fallback); return throwError(() => error);
  }
}
