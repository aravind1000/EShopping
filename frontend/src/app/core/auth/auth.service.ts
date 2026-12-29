import { WalletService } from '../services/wallet.service';
import { CartService } from '../services/cart.service';
import { Injectable, signal, computed, Injector } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Router } from '@angular/router';
import { Observable, tap, catchError, throwError, map, switchMap, defer } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  AuthResponse,
  LoginRequest,
  RegisterRequest,
  RefreshTokenRequest,
  ForgotPasswordRequest,
  ResetPasswordRequest,
  ChangePasswordRequest,
  UserDto,
  UserRole,
  AccountStatus
} from '../models/auth.models';
import { NotificationService } from '../services/notification.service';
import { ToastService } from '../services/toast.service';

const ACCESS_TOKEN_KEY = 'esz_access_token';
const REFRESH_TOKEN_KEY = 'esz_refresh_token';
const USER_KEY = 'esz_user';

@Injectable({
  providedIn: 'root'
})
export class AuthService {
  private readonly baseUrl = `${environment.apiBaseUrl}/api/v1/auth`;

  private getStoredToken(): string | null {
    const token = localStorage.getItem(ACCESS_TOKEN_KEY);
    if (token && (token.includes('.simulated') || token.endsWith('.social') ||
        token.startsWith('jwt_access_token_') || token.startsWith('social_jwt_token_'))) {
      // Legacy demo credentials cannot authenticate requests to the real services.
      localStorage.removeItem(ACCESS_TOKEN_KEY);
      localStorage.removeItem(REFRESH_TOKEN_KEY);
      localStorage.removeItem(USER_KEY);
      return null;
    }
    return token;
  }

  private accessTokenSignal = signal<string | null>(this.getStoredToken());
  private refreshTokenSignal = signal<string | null>(localStorage.getItem(REFRESH_TOKEN_KEY));
  private currentUserSignal = signal<UserDto | null>(this.getStoredUser());
  private sessionVersion = 0;

  public accessToken = this.accessTokenSignal.asReadonly();
  public refreshToken = this.refreshTokenSignal.asReadonly();
  public currentUser = this.currentUserSignal.asReadonly();

  public isAuthenticated = computed(() => !!this.accessTokenSignal() && !!this.currentUserSignal());
  public userRole = computed<UserRole | null>(() => this.currentUserSignal()?.role ?? null);
  public isCustomer = computed(() => this.isAuthenticated() && this.userRole() === 'CUSTOMER');
  public isMerchant = computed(() => this.isAuthenticated() && this.userRole() === 'MERCHANT');
  public isAdmin = computed(() => this.isAuthenticated() && this.userRole() === 'ADMIN');
  public isDeliveryAgent = computed(() => this.isAuthenticated() && this.userRole() === 'DELIVERY_AGENT');

  constructor(
    private http: HttpClient,
    private router: Router,
    private toast: ToastService,
    private injector: Injector
  ) { localStorage.removeItem('esz_registered_users'); }

  private getStoredUser(): UserDto | null {
    try {
      const stored = localStorage.getItem(USER_KEY);
      return stored ? JSON.parse(stored) : null;
    } catch {
      return null;
    }
  }

  register(request: RegisterRequest): Observable<UserDto> {
    return this.http.post<UserDto>(`${this.baseUrl}/register`, request).pipe(
      tap(user => user.enabled ? this.toast.success('Account created. Please sign in.') : this.toast.info('Registration submitted for administrator approval.')),
      catchError(error => this.fail(error, 'Unable to create your account.'))
    );
  }

  login(request: LoginRequest, returnUrl?: string): Observable<AuthResponse> {
    const usernameOrEmail = (request.username || request.usernameOrEmail || request.email || '').trim();
    const password = request.password || '';
    const payload = {
      username: usernameOrEmail,
      usernameOrEmail: usernameOrEmail,
      password: password
    };

    return this.http.post<AuthResponse>(`${this.baseUrl}/login`, payload).pipe(
      tap(response => {
        this.storeAuthData(response);
        this.toast.success(`Welcome back, ${response.username}!`);
        this.redirectAfterLogin(response.role, returnUrl);
      }),
      catchError(err => {
        const errorMsg = err.error?.message || err.error?.error || (err.status === 401 ? 'Invalid username or password. Please check your credentials.' : 'Unable to connect to authentication service.');
        this.toast.error(errorMsg);
        return throwError(() => err);
      })
    );
  }

  approvePartner(userId: number): Observable<UserDto> { return this.updateUserStatus(userId, 'ACTIVE', true); }
  rejectPartner(userId: number, _reason?: string): Observable<UserDto> { return this.updateUserStatus(userId, 'DEACTIVATED', false); }

  handleSocialAuthLogin(socialUser: { email: string; username: string; avatarUrl?: string }, returnUrl?: string): void {
    this.socialSignIn(socialUser, returnUrl);
  }
  handleSocialAuthRegister(socialUser: { email: string; username: string; role?: UserRole; avatarUrl?: string; assignedCategoryId?: number; assignedCategoryName?: string }): void {
    this.socialSignIn(socialUser);
  }
  handleSocialAuthSuccess(socialUser: { email: string; username: string; role?: UserRole; avatarUrl?: string }, returnUrl?: string): void {
    this.socialSignIn(socialUser, returnUrl);
  }
  private socialSignIn(socialUser: { email: string; username: string; role?: UserRole; avatarUrl?: string; assignedCategoryId?: number; assignedCategoryName?: string }, returnUrl?: string): void {
    this.http.post<AuthResponse>(`${this.baseUrl}/social-login`, { ...socialUser, provider: 'GOOGLE', role: socialUser.role || 'CUSTOMER' }).subscribe({
      next: response => { this.storeAuthData(response); this.redirectAfterLogin(response.role, returnUrl); },
      error: error => this.toast.error(error?.error?.message || 'Social sign in is unavailable. Please use your username and password.')
    });
  }

  refreshAccessToken(): Observable<AuthResponse> {
    const token = this.refreshTokenSignal();
    const session = this.sessionVersion;
    if (!token) {
      this.logout(false);
      return throwError(() => new Error('No refresh token available'));
    }

    const request: RefreshTokenRequest = { refreshToken: token };
    return this.http.post<AuthResponse>(`${this.baseUrl}/refresh`, request).pipe(
      tap(response => {
        if (this.sessionVersion !== session || this.refreshTokenSignal() !== token) throw new Error('The account session changed while refreshing.');
        this.storeAuthData(response, true);
      }),
      catchError(err => {
        if (this.sessionVersion === session && this.refreshTokenSignal() === token) this.logout(false);
        return throwError(() => err);
      })
    );
  }

  fetchCurrentUser(): Observable<UserDto> {
    return defer(() => {
      const session = this.sessionVersion;
      return this.http.get<UserDto>(`${this.baseUrl}/me`).pipe(
        tap(user => {
          if (this.sessionVersion !== session) throw new Error('The account session changed while loading the user.');
          this.currentUserSignal.set(user);
          localStorage.setItem(USER_KEY, JSON.stringify(user));
        })
      );
    });
  }

  forgotPassword(request: ForgotPasswordRequest): Observable<any> {
    return this.http.post(`${this.baseUrl}/forgot-password`, request).pipe(
      tap((res: any) => this.toast.info(res?.message || 'If an account exists, reset instructions will be sent.')),
      catchError(error => this.fail(error, 'Unable to request a password reset.'))
    );
  }
  resetPassword(request: ResetPasswordRequest): Observable<any> {
    return this.http.post(`${this.baseUrl}/reset-password`, request).pipe(
      tap(() => { this.clearLocalSession(); this.toast.success('Password reset successfully.'); this.router.navigate(['/login']); }),
      catchError(error => this.fail(error, 'Unable to reset your password.'))
    );
  }
  changePassword(request: ChangePasswordRequest): Observable<any> {
    return this.http.post(`${this.baseUrl}/change-password`, request).pipe(
      tap(() => { this.clearLocalSession(); this.toast.success('Password changed successfully. Please sign in again.'); this.router.navigate(['/login']); }),
      catchError(error => this.fail(error, 'Unable to change your password.'))
    );
  }

  logout(showNotification: boolean = true): void {
    if (this.accessTokenSignal()) {
      this.http.post(`${this.baseUrl}/logout`, {}).subscribe({
        error: () => {}
      });
    }

    this.clearLocalSession();
    if (showNotification) this.toast.info('You have been logged out.');
    this.router.navigate(['/login']);
  }

  private clearLocalSession(): void {
    this.sessionVersion++;
    this.resetNotifications();
    localStorage.removeItem(ACCESS_TOKEN_KEY);
    localStorage.removeItem(REFRESH_TOKEN_KEY);
    localStorage.removeItem(USER_KEY);

    this.accessTokenSignal.set(null);
    this.refreshTokenSignal.set(null);
    this.currentUserSignal.set(null);

  }

  private storeAuthData(response: AuthResponse, preserveSession = false): void {
    if (!preserveSession) {
      this.sessionVersion++;
      this.resetNotifications();
    }
    localStorage.setItem(ACCESS_TOKEN_KEY, response.accessToken);
    if (response.refreshToken) {
      localStorage.setItem(REFRESH_TOKEN_KEY, response.refreshToken);
      this.refreshTokenSignal.set(response.refreshToken);
    } else {
      localStorage.removeItem(REFRESH_TOKEN_KEY);
      this.refreshTokenSignal.set(null);
    }
    this.accessTokenSignal.set(response.accessToken);

    const user: UserDto = {
      id: response.userId,
      username: response.username,
      email: response.email,
      role: response.role,
      assignedCategoryId: response.assignedCategoryId,
      assignedCategoryName: response.assignedCategoryName,
      enabled: true,
      accountStatus: 'ACTIVE',
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString()
    };

    localStorage.setItem(USER_KEY, JSON.stringify(user));
    this.currentUserSignal.set(user);
  }

  public redirectAfterLogin(role: UserRole, returnUrl?: string): void {
    if (returnUrl && returnUrl !== '/' && returnUrl !== '/login' && returnUrl !== '/register') {
      this.router.navigateByUrl(returnUrl);
      return;
    }
    switch (role) {
      case 'MERCHANT':
        this.router.navigate(['/merchant/dashboard']);
        break;
      case 'ADMIN':
        this.router.navigate(['/admin/dashboard']);
        break;
      case 'DELIVERY_AGENT':
        this.router.navigate(['/delivery/dashboard']);
        break;
      case 'CUSTOMER':
      default:
        this.router.navigate(['/']);
        break;
    }
  }

  getRawToken(): string | null {
    return this.accessTokenSignal();
  }

  getSessionVersion(): number { return this.sessionVersion; }

  getDeliveryAgents(): Observable<UserDto[]> {
    return this.http.get<UserDto[]>(`${this.baseUrl}/agents`).pipe(map(users => users.filter(user => user.enabled && user.accountStatus === 'ACTIVE')));
  }
  getUsers(role?: UserRole): Observable<UserDto[]> {
    return this.http.get<UserDto[]>(`${this.baseUrl}/users`, { params: role ? new HttpParams().set('role', role) : new HttpParams() });
  }
  updateUserRole(userId: number, role: UserRole): Observable<UserDto> {
    return this.updateAccount(userId, 'role', new HttpParams().set('role', role));
  }
  updateUserStatus(userId: number, status: AccountStatus, enabled?: boolean): Observable<UserDto> {
    let params = new HttpParams().set('status', status);
    if (enabled !== undefined) params = params.set('enabled', String(enabled));
    return this.updateAccount(userId, 'status', params);
  }
  toggleUserEnabled(userId: number): Observable<UserDto> {
    return this.getUsers().pipe(switchMap(users => {
      const user = users.find(item => item.id === userId);
      return user ? this.updateUserStatus(userId, user.enabled ? 'DEACTIVATED' : 'ACTIVE', !user.enabled) : throwError(() => new Error('User not found'));
    }));
  }
  deleteUser(userId: number): Observable<any> {
    return this.http.delete(`${this.baseUrl}/users/${userId}`).pipe(
      tap(() => this.toast.success('User account removed.')),
      catchError(error => this.fail(error, 'Unable to delete user account.'))
    );
  }
  updateUserCategory(userId: number, categoryId: number, categoryName: string): Observable<UserDto> {
    return this.updateAccount(userId, 'category', new HttpParams().set('categoryId', categoryId).set('categoryName', categoryName));
  }
  updateUserAccount(userId: number, request: { role: UserRole; assignedCategoryId?: number; assignedCategoryName?: string; accountStatus: AccountStatus; enabled: boolean }): Observable<UserDto> {
    const session = this.sessionVersion;
    return this.http.put<UserDto>(`${this.baseUrl}/users/${userId}`, request).pipe(
      tap(user => {
        if (this.sessionVersion !== session) return;
        if (this.currentUserSignal()?.id === user.id) { this.currentUserSignal.set(user); localStorage.setItem(USER_KEY, JSON.stringify(user)); }
        this.toast.success('User account updated.');
      }), catchError(error => this.fail(error, 'Unable to update user account.'))
    );
  }
  adminCreateUser(request: RegisterRequest): Observable<UserDto> {
    return this.http.post<UserDto>(`${this.baseUrl}/users`, request).pipe(
      tap(() => this.toast.success('User account created.')),
      catchError(error => this.fail(error, 'Unable to create user account.'))
    );
  }
  private updateAccount(userId: number, action: string, params: HttpParams): Observable<UserDto> {
    const session = this.sessionVersion;
    return this.http.put<UserDto>(`${this.baseUrl}/users/${userId}/${action}`, {}, { params }).pipe(
      tap(user => {
        if (this.sessionVersion !== session) return;
        if (this.currentUserSignal()?.id === user.id) { this.currentUserSignal.set(user); localStorage.setItem(USER_KEY, JSON.stringify(user)); }
        this.toast.success('User account updated.');
      }),
      catchError(error => this.fail(error, 'Unable to update user account.'))
    );
  }
  private resetNotifications(): void {
    // Lazy resolution avoids circular authentication dependencies.
    try { this.injector.get(WalletService).resetSession(); } catch { /* Optional in isolated service tests. */ }
    try { this.injector.get(CartService).resetLocalState(); } catch { /* Optional in isolated service tests. */ }
    try { this.injector.get(NotificationService).resetSession(); } catch { /* Optional in isolated service tests. */ }
  }
  private fail(error: any, message: string): Observable<never> {
    this.toast.error(error?.error?.message || message);
    return throwError(() => error);
  }

}
