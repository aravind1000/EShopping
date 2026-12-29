import { Injectable, signal, computed, Injector } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, tap, throwError, catchError, filter } from 'rxjs';
import { environment } from '../../../environments/environment';
import { WalletDto, WalletTransactionDto, WalletTopUpRequest, MerchantWalletDto, SettlementDto, PlatformCommissionSummaryDto } from '../models/wallet.models';
import { Page } from '../models/api-response.models';
import { ToastService } from './toast.service';
import { AuthService } from '../auth/auth.service';

@Injectable({providedIn:'root'})
export class WalletService {
  private readonly baseUrl=`${environment.apiBaseUrl}/api/v1/wallet`;
  private readonly walletSignal=signal<WalletDto|null>(null);
  readonly wallet=this.walletSignal.asReadonly();
  readonly balance=computed(()=>this.walletSignal()?.balance ?? 0);
  private owner='';private sessionVersion=0;
  constructor(private http:HttpClient,private toast:ToastService,private authService:AuthService,private injector:Injector) {this.owner=this.identity();}
  private identity():string {const user=this.authService.currentUser();return user?user.id+':'+user.username+':'+user.role:'';}
  resetSession():void {this.sessionVersion++;this.owner=this.identity();this.walletSignal.set(null);}
  refreshLocalState():void {if(this.identity()!==this.owner)this.resetSession();}
  private current(version:number,owner:string):boolean {return version===this.sessionVersion && owner===this.identity();}
  getWallet():Observable<WalletDto> {
    this.refreshLocalState();const version=this.sessionVersion,owner=this.owner;
    return this.http.get<WalletDto>(this.baseUrl+'/me').pipe(filter(()=>this.current(version,owner)),tap(wallet=>this.walletSignal.set(wallet)));
  }
  topUp(request:number|WalletTopUpRequest):Observable<WalletDto> {
    const amount=typeof request==='number'?request:Number(request.amount);
    if(!Number.isFinite(amount)||amount<=0){this.toast.error('Enter a valid top-up amount greater than zero.');return throwError(()=>new Error('Invalid top-up amount'));}
    this.refreshLocalState();const version=this.sessionVersion,owner=this.owner;
    const payload={amount,referenceId:typeof request==='number'?crypto.randomUUID():request.referenceId};
    return this.http.post<WalletDto>(this.baseUrl+'/top-up',payload).pipe(
      filter(()=>this.current(version,owner)),tap(wallet=>{this.walletSignal.set(wallet);this.toast.success('Wallet top-up completed.');}),
      catchError(error=>{if(this.current(version,owner))this.toast.error(error?.error?.message||'Unable to top up your wallet. Please retry.');return throwError(()=>error);})
    );
  }
  deduct(amount:number,description:string):void {throw new Error('Wallet payments must be processed through server checkout.');}
  getTransactions(page=0,size=10):Observable<Page<WalletTransactionDto>> {
    this.refreshLocalState();const version=this.sessionVersion,owner=this.owner;
    return this.http.get<Page<WalletTransactionDto>>(this.baseUrl+'/transactions',{params:new HttpParams().set('page',page).set('size',size)}).pipe(filter(()=>this.current(version,owner)));
  }
  getMerchantWallet(merchantId?: number): Observable<MerchantWalletDto> {
    let params = new HttpParams();
    if (merchantId) params = params.set('merchantId', merchantId.toString());

    return this.http.get<MerchantWalletDto>(`${environment.apiBaseUrl}/api/v1/merchant/wallet`, { params });
  }

  getMerchantSettlements(status?: string, page: number = 0, size: number = 10): Observable<Page<SettlementDto>> {
    let params = new HttpParams()
      .set('page', page.toString())
      .set('size', size.toString());
    if (status) params = params.set('status', status);

    params = params.set('sort', 'createdAt,desc');
    return this.http.get<Page<SettlementDto>>(`${environment.apiBaseUrl}/api/v1/merchant/settlements`, { params });
  }

  getMerchantTransactions(page: number = 0, size: number = 10): Observable<Page<WalletTransactionDto>> {
    const params = new HttpParams().set('page', page).set('size', size).set('sort', 'createdAt,desc');
    return this.http.get<Page<WalletTransactionDto>>(`${environment.apiBaseUrl}/api/v1/merchant/transactions`, { params });
  }

  getAdminCommissions(): Observable<PlatformCommissionSummaryDto> {
    return this.http.get<PlatformCommissionSummaryDto>(`${environment.apiBaseUrl}/api/v1/admin/commissions`);
  }
}
