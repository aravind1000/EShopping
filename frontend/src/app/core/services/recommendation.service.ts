import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, tap } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ProductRecommendationDto, FrequentlyPurchasedTogetherDto, UserCategoryPreferenceDto, SearchEventRequest } from '../models/recommendation.models';
import { ProductService } from './product.service';
import { AuthService } from '../auth/auth.service';
import { ReviewService } from './review.service';
export interface CustomerSearchInsight { query: string; categoryName?: string; count: number; lastSearchedAt: number; }
@Injectable({ providedIn: 'root' })
export class RecommendationService {
  private readonly baseUrl = `${environment.apiBaseUrl}/api/v1/recommendations`;
  constructor(private http: HttpClient, private productService: ProductService, private authService: AuthService, private reviewService: ReviewService) {}
  private get key(): string { return 'esz_customer_searches_' + (this.authService.currentUser()?.id ?? 'guest'); }
  getCustomerSearchHistory(): CustomerSearchInsight[] { try { return JSON.parse(localStorage.getItem(this.key) || '[]'); } catch { return []; } }
  recordSearchActivity(query: string, categoryId?: number, categoryName?: string): Observable<void> {
    const request: SearchEventRequest = {query:query.trim(), categoryId, categoryName};
    return this.http.post<void>(this.baseUrl + '/events/search', request).pipe(tap(() => {
      try {
        const history=this.getCustomerSearchHistory();const existing=history.find(item=>item.query.toLowerCase()===query.trim().toLowerCase());
        if(existing){existing.count++;existing.lastSearchedAt=Date.now();}else history.unshift({query:query.trim(),categoryName,count:1,lastSearchedAt:Date.now()});
        localStorage.setItem(this.key,JSON.stringify(history.slice(0,30)));
      }catch{}
    }));
  }
  getCustomerTopSearchedCategory(): {categoryName:string;searchCount:number} | null {
    const counts=new Map<string,number>();this.getCustomerSearchHistory().forEach(item=>{if(item.categoryName)counts.set(item.categoryName,(counts.get(item.categoryName)||0)+item.count);});
    const best=[...counts.entries()].sort((a,b)=>b[1]-a[1])[0];return best?{categoryName:best[0],searchCount:best[1]}:null;
  }
  getMostSearched(period='7D',limit=8): Observable<ProductRecommendationDto[]> { return this.http.get<ProductRecommendationDto[]>(this.baseUrl+'/most-searched',{params:new HttpParams().set('period',period).set('limit',limit)}); }
  getMostPurchased(period='30D',limit=8): Observable<ProductRecommendationDto[]> { return this.http.get<ProductRecommendationDto[]>(this.baseUrl+'/most-purchased',{params:new HttpParams().set('period',period).set('limit',limit)}); }
  getTopRated(limit=8): Observable<ProductRecommendationDto[]> { return this.http.get<ProductRecommendationDto[]>(this.baseUrl+'/top-rated',{params:new HttpParams().set('limit',limit)}); }
  getTrending(limit=8): Observable<ProductRecommendationDto[]> { return this.http.get<ProductRecommendationDto[]>(this.baseUrl+'/trending',{params:new HttpParams().set('limit',limit)}); }
  getFrequentlyPurchasedTogether(productId:number,limit=4): Observable<FrequentlyPurchasedTogetherDto> { return this.http.get<FrequentlyPurchasedTogetherDto>(`${this.baseUrl}/product/${productId}/frequently-purchased`,{params:new HttpParams().set('limit',limit)}); }
  getUserPreferences(limit=8): Observable<ProductRecommendationDto[]> { return this.http.get<ProductRecommendationDto[]>(this.baseUrl+'/user/preferences',{params:new HttpParams().set('limit',limit)}); }
  getUserCategoryStats(): Observable<UserCategoryPreferenceDto[]> { return this.http.get<UserCategoryPreferenceDto[]>(this.baseUrl+'/user/category-stats'); }
}
