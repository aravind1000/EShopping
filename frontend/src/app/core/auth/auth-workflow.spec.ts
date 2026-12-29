import { HttpClient, HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Injector } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { Subject } from 'rxjs';
import { environment } from '../../../environments/environment';
import { authInterceptor } from '../interceptors/auth.interceptor';
import { AuthResponse, RegisterRequest } from '../models/auth.models';
import { ToastService } from '../services/toast.service';
import { AuthService } from './auth.service';

const authUrl = `${environment.apiBaseUrl}/api/v1/auth`;
const storageKeys = ['esz_access_token', 'esz_refresh_token', 'esz_user', 'esz_registered_users'];
const response: AuthResponse = {
  accessToken: 'real-server-access-token', refreshToken: 'real-server-refresh-token',
  tokenType: 'Bearer', expiresIn: 3600, userId: 919192,
  username: 'auth_workflow_test', email: 'auth-workflow@example.test', role: 'CUSTOMER'
};

describe('Real authentication workflow', () => {
  let controller: HttpTestingController;
  let http: HttpClient;
  let router: jasmine.SpyObj<Router>;
  let toast: jasmine.SpyObj<ToastService>;
  let savedStorage: Map<string, string | null>;

  beforeEach(() => {
    savedStorage = new Map(storageKeys.map(key => [key, localStorage.getItem(key)]));
    storageKeys.forEach(key => localStorage.removeItem(key));
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
    router = jasmine.createSpyObj('Router', ['navigate', 'navigateByUrl']);
    toast = jasmine.createSpyObj('ToastService', ['success', 'info', 'error']);
  });

  afterEach(() => {
    controller.verify();
    savedStorage.forEach((value, key) => {
      if (value === null) localStorage.removeItem(key);
      else localStorage.setItem(key, value);
    });
  });

  function service(): AuthService {
    return new AuthService(http, router, toast, {} as Injector);
  }

  ['john_doe', 'admin'].forEach(username => {
    it(`does not sign in the local ${username} account when the backend rejects login`, () => {
      const auth = service();
      const error = jasmine.createSpy('error');
      auth.login({ usernameOrEmail: username, password: 'Password@123' }).subscribe({
        next: () => fail('Backend rejected login'), error
      });
      controller.expectOne(`${authUrl}/login`).flush({ message: 'Invalid credentials' }, { status: 401, statusText: 'Unauthorized' });
      expect(error).toHaveBeenCalled();
      expect(auth.isAuthenticated()).toBeFalse();
      expect(localStorage.getItem('esz_access_token')).toBeNull();
      expect(localStorage.getItem('esz_user')).toBeNull();
      expect(toast.success).not.toHaveBeenCalled();
      expect(toast.error).toHaveBeenCalledWith('Invalid credentials');
      expect(router.navigate).not.toHaveBeenCalled();
    });
  });

  it('does not persist an account or announce success when registration fails', () => {
    const auth = service();
    const request: RegisterRequest = {
      username: response.username, email: response.email, password: 'Example@123', role: 'CUSTOMER'
    };
    const error = jasmine.createSpy('error');
    auth.register(request).subscribe({ next: () => fail('Registration failed'), error });
    controller.expectOne(`${authUrl}/register`).flush({ message: 'Authentication service unavailable' }, { status: 503, statusText: 'Unavailable' });
    expect(error).toHaveBeenCalled();
    expect(localStorage.getItem('esz_registered_users')).toBeNull();
    expect(auth.isAuthenticated()).toBeFalse();
    expect(toast.success).not.toHaveBeenCalled();
    expect(toast.info).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith('Authentication service unavailable');
  });

  it('does not let a stale browser partner registry block a real approved server login', () => {
    localStorage.setItem('esz_registered_users', JSON.stringify([{username: 'approved_partner', enabled: false, role:'MERCHANT'}]));
    const auth = service();
    auth.login({usernameOrEmail:'approved_partner',password:'Example@123'}).subscribe();
    controller.expectOne(authUrl + '/login').flush({...response,role:'MERCHANT',username:'approved_partner'});
    expect(auth.isAuthenticated()).toBeTrue(); expect(localStorage.getItem('esz_registered_users')).toBeNull();
  });
  it('stores the server registration id and never saves a plaintext password or dispatches an extra notification', () => {
    const auth = service(), next = jasmine.createSpy('next');
    auth.register({username:response.username,email:response.email,password:'Example@123',role:'CUSTOMER'}).subscribe(next);
    const user = {id:77,username:response.username,email:response.email,enabled:true,role:'CUSTOMER'};
    controller.expectOne(authUrl + '/register').flush(user);
    expect(next).toHaveBeenCalledWith(user); expect(localStorage.getItem('esz_registered_users')).toBeNull();
  });
  ['role','status','category'].forEach(action => it('does not pretend an admin ' + action + ' update succeeded when rejected', () => {
    const auth = service(), error = jasmine.createSpy('error');
    const request = action === 'role' ? auth.updateUserRole(7,'MERCHANT') : action === 'status' ? auth.updateUserStatus(7,'ACTIVE',true) : auth.updateUserCategory(7,1,'Electronics');
    request.subscribe({next:()=>fail('Rejected update'),error});
    controller.expectOne(req => req.url === authUrl + '/users/7/' + action).flush({message:'Rejected'}, {status:403,statusText:'Forbidden'});
    expect(error).toHaveBeenCalled(); expect(toast.success).not.toHaveBeenCalled();
  }));
  it('does not mask directory or deletion failures with browser accounts', () => {
    const auth=service(), directoryError=jasmine.createSpy('directoryError'), deleteError=jasmine.createSpy('deleteError');
    auth.getUsers().subscribe({next:()=>fail('Directory unavailable'),error:directoryError});
    controller.expectOne(authUrl + '/users').flush({}, {status:503,statusText:'Unavailable'});
    auth.deleteUser(7).subscribe({next:()=>fail('Delete rejected'),error:deleteError});
    controller.expectOne(authUrl + '/users/7').flush({}, {status:409,statusText:'Conflict'});
    expect(directoryError).toHaveBeenCalled(); expect(deleteError).toHaveBeenCalled(); expect(toast.success).not.toHaveBeenCalled();
  });
  ['forgot-password','reset-password','change-password'].forEach(path => it('surfaces ' + path + ' failure instead of announcing success', () => {
    const auth=service(), error=jasmine.createSpy('error');
    const call = path === 'forgot-password' ? auth.forgotPassword({email:response.email}) : path === 'reset-password' ? auth.resetPassword({token:'expired',newPassword:'Example@123'}) : auth.changePassword({currentPassword:'bad',newPassword:'Example@123'});
    call.subscribe({next:()=>fail('Password operation rejected'),error});
    controller.expectOne(authUrl + '/' + path).flush({}, {status:400,statusText:'Bad Request'});
    expect(error).toHaveBeenCalled(); expect(toast.success).not.toHaveBeenCalled(); expect(toast.info).not.toHaveBeenCalled();
  }));
  it('does not create a counterfeit social login session after a server rejection', () => {
    const auth=service(); auth.handleSocialAuthLogin({email:response.email,username:response.username});
    controller.expectOne(authUrl + '/social-login').flush({}, {status:400,statusText:'Bad Request'});
    expect(auth.isAuthenticated()).toBeFalse(); expect(router.navigate).not.toHaveBeenCalled();
  });

  ['header.payload.simulated', 'jwt_access_token_123', 'header.payload.social', 'social_jwt_token_123'].forEach(token => {
    it(`invalidates legacy session ${token} without logging in automatically`, () => {
      localStorage.setItem('esz_access_token', token);
      localStorage.setItem('esz_refresh_token', 'legacy-refresh');
      localStorage.setItem('esz_user', JSON.stringify({ id: 10, username: 'admin', role: 'ADMIN' }));
      const auth = service();
      expect(auth.isAuthenticated()).toBeFalse();
      expect(auth.currentUser()).toBeNull();
      expect(auth.getRawToken()).toBeNull();
      storageKeys.slice(0, 3).forEach(key => expect(localStorage.getItem(key)).toBeNull());
      controller.expectNone(`${authUrl}/login`);
    });
  });

  it('preserves a real server session without making an automatic login request', () => {
    localStorage.setItem('esz_access_token', response.accessToken);
    localStorage.setItem('esz_refresh_token', response.refreshToken);
    localStorage.setItem('esz_user', JSON.stringify({ id: response.userId, username: response.username, role: 'ADMIN' }));
    const auth = service();
    expect(auth.isAuthenticated()).toBeTrue();
    expect(auth.getRawToken()).toBe(response.accessToken);
    controller.expectNone(`${authUrl}/login`);
  });

  it('stores and uses a successful server login', () => {
    const auth = service();
    auth.login({ usernameOrEmail: response.username, password: 'Example@123' }).subscribe();
    controller.expectOne(`${authUrl}/login`).flush(response);
    expect(auth.isAuthenticated()).toBeTrue();
    expect(auth.getRawToken()).toBe(response.accessToken);
    expect(auth.currentUser()?.id).toBe(response.userId);
    expect(router.navigate).toHaveBeenCalledWith(['/']);
  });

  it('does not let an earlier refresh replace a newer account session', () => {
    const auth = service();
    auth.login({ usernameOrEmail: response.username, password: 'Example@123' }).subscribe();
    controller.expectOne(authUrl + '/login').flush(response);
    const refreshError = jasmine.createSpy('refreshError');
    auth.refreshAccessToken().subscribe({ error: refreshError });
    const earlier = controller.expectOne(authUrl + '/refresh');
    auth.login({ usernameOrEmail: 'second_account', password: 'Example@123' }).subscribe();
    controller.expectOne(authUrl + '/login').flush({ ...response, userId: 999, username: 'second_account', accessToken: 'second-access', refreshToken: 'second-refresh' });
    earlier.flush({ ...response, accessToken: 'stale-refresh-access', refreshToken: 'stale-refresh-token' });
    expect(refreshError).toHaveBeenCalled();
    expect(auth.currentUser()?.id).toBe(999);
    expect(auth.getRawToken()).toBe('second-access');
    controller.expectNone(authUrl + '/logout');
  });

  it('preserves cart and wallet request scopes when refreshing the same account', () => {
    const reset = jasmine.createSpy('resetSessionState');
    const injector = { get: () => ({ resetSession: reset, resetLocalState: reset }) } as unknown as Injector;
    const auth = new AuthService(http, router, toast, injector);
    auth.login({ usernameOrEmail: response.username, password: 'Example@123' }).subscribe();
    controller.expectOne(authUrl + '/login').flush(response);
    expect(reset).toHaveBeenCalledTimes(3);
    const session = auth.getSessionVersion(); reset.calls.reset();
    auth.refreshAccessToken().subscribe();
    controller.expectOne(authUrl + '/refresh').flush({ ...response, accessToken: 'renewed-access', refreshToken: 'renewed-refresh' });
    expect(reset).not.toHaveBeenCalled();
    expect(auth.getSessionVersion()).toBe(session);
    expect(auth.getRawToken()).toBe('renewed-access');
  });

  ['login', 'logout'].forEach(action => it('ignores a current-user response from before a newer ' + action, () => {
    const auth = service();
    auth.login({ usernameOrEmail: response.username, password: 'Example@123' }).subscribe();
    controller.expectOne(authUrl + '/login').flush(response);
    const error = jasmine.createSpy('obsoleteCurrentUser');
    auth.fetchCurrentUser().subscribe({ next: () => fail('Obsolete user must not be emitted'), error });
    const earlier = controller.expectOne(authUrl + '/me');
    if (action === 'login') {
      auth.login({ usernameOrEmail: 'new_account', password: 'Example@123' }).subscribe();
      controller.expectOne(authUrl + '/login').flush({ ...response, userId: 999, username: 'new_account', accessToken: 'new-access', refreshToken: 'new-refresh' });
    } else {
      auth.logout(false); controller.expectOne(authUrl + '/logout').flush({});
    }
    earlier.flush({ id: response.userId, username: response.username, role: response.role });
    expect(error).toHaveBeenCalled();
    expect(auth.currentUser()?.id ?? null).toBe(action === 'login' ? 999 : null);
    const stored = localStorage.getItem('esz_user');
    expect(stored ? JSON.parse(stored).id : null).toBe(action === 'login' ? 999 : null);
  }));

  ['role', 'account'].forEach(action => it('does not apply an old self-account ' + action + ' response to a later login', () => {
    const auth = service();
    auth.login({ usernameOrEmail: response.username, password: 'Example@123' }).subscribe();
    controller.expectOne(authUrl + '/login').flush({ ...response, role: 'ADMIN' });
    const update = action === 'role' ? auth.updateUserRole(response.userId, 'ADMIN')
      : auth.updateUserAccount(response.userId, { role: 'ADMIN', accountStatus: 'ACTIVE', enabled: true });
    update.subscribe();
    const earlier = controller.expectOne(request => request.url === authUrl + '/users/' + response.userId + (action === 'role' ? '/role' : ''));
    auth.logout(false); controller.expectOne(authUrl + '/logout').flush({});
    auth.login({ usernameOrEmail: response.username, password: 'Example@123' }).subscribe();
    controller.expectOne(authUrl + '/login').flush({ ...response, role: 'ADMIN', email: 'current@example.test', accessToken: 'new-access', refreshToken: 'new-refresh' });
    earlier.flush({ id: response.userId, username: response.username, role: 'ADMIN', email: 'old@example.test' });
    expect(auth.currentUser()?.email).toBe('current@example.test');
    expect(auth.getRawToken()).toBe('new-access');
  }));
});

describe('Concurrent authentication refresh', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let auth: jasmine.SpyObj<AuthService>;
  let refresh: Subject<AuthResponse>;

  beforeEach(() => {
    refresh = new Subject<AuthResponse>();
    auth = jasmine.createSpyObj('AuthService', ['getRawToken', 'getSessionVersion', 'refreshAccessToken', 'logout']);
    auth.getRawToken.and.returnValue('expired-token');
    auth.getSessionVersion.and.returnValue(0);
    auth.refreshAccessToken.and.returnValue(refresh);
    TestBed.configureTestingModule({ providers: [
      provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(),
      { provide: AuthService, useValue: auth },
      { provide: ToastService, useValue: jasmine.createSpyObj('ToastService', ['error']) }
    ] });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => { refresh.complete(); controller.verify(); });

  it('fails every waiting request when token refresh fails instead of leaving requests pending', () => {
    const firstError = jasmine.createSpy('firstError');
    const secondError = jasmine.createSpy('secondError');
    http.get(environment.apiBaseUrl + '/first-protected').subscribe({ next: () => fail('Unauthorized'), error: firstError });
    http.get(environment.apiBaseUrl + '/second-protected').subscribe({ next: () => fail('Unauthorized'), error: secondError });
    controller.expectOne(environment.apiBaseUrl + '/first-protected').flush({}, { status: 401, statusText: 'Unauthorized' });
    controller.expectOne(environment.apiBaseUrl + '/second-protected').flush({}, { status: 401, statusText: 'Unauthorized' });
    expect(auth.refreshAccessToken).toHaveBeenCalledTimes(1);
    expect(firstError).not.toHaveBeenCalled();
    expect(secondError).not.toHaveBeenCalled();
    const failure = new HttpErrorResponse({ status: 401, statusText: 'Refresh rejected' });
    refresh.error(failure);
    expect(firstError).toHaveBeenCalledWith(failure);
    expect(secondError).toHaveBeenCalledWith(failure);
    expect(auth.logout).toHaveBeenCalledTimes(1);
  });

  it('retries all waiting requests with one successful refresh', () => {
    const firstNext = jasmine.createSpy('firstNext');
    const secondNext = jasmine.createSpy('secondNext');
    http.get(environment.apiBaseUrl + '/first-protected').subscribe(firstNext);
    http.get(environment.apiBaseUrl + '/second-protected').subscribe(secondNext);
    controller.expectOne(environment.apiBaseUrl + '/first-protected').flush({}, { status: 401, statusText: 'Unauthorized' });
    controller.expectOne(environment.apiBaseUrl + '/second-protected').flush({}, { status: 401, statusText: 'Unauthorized' });
    refresh.next(response);
    refresh.complete();
    [environment.apiBaseUrl + '/first-protected', environment.apiBaseUrl + '/second-protected'].forEach(url => {
      const retry = controller.expectOne(url);
      expect(retry.request.headers.get('Authorization')).toBe(`Bearer ${response.accessToken}`);
      retry.flush({ ok: true });
    });
    expect(auth.refreshAccessToken).toHaveBeenCalledTimes(1);
    expect(auth.logout).not.toHaveBeenCalled();
    expect(firstNext).toHaveBeenCalledWith({ ok: true });
    expect(secondNext).toHaveBeenCalledWith({ ok: true });
  });

  it('preserves the session if a retried request fails after a successful refresh', () => {
    const error = jasmine.createSpy('error');
    http.get(environment.apiBaseUrl + '/protected').subscribe({ next: () => fail('Request failed'), error });
    controller.expectOne(environment.apiBaseUrl + '/protected').flush({}, { status: 401, statusText: 'Unauthorized' });
    refresh.next(response);
    refresh.complete();
    controller.expectOne(environment.apiBaseUrl + '/protected').flush({}, { status: 500, statusText: 'Service error' });
    expect(error).toHaveBeenCalled();
    expect(auth.logout).not.toHaveBeenCalled();
  });

  it('never sends the application token to an external host or refreshes its errors', () => {
    http.get('https://assets.example.test/image').subscribe({ error: () => {} });
    const external = controller.expectOne('https://assets.example.test/image');
    expect(external.request.headers.has('Authorization')).toBeFalse();
    external.flush({}, { status: 401, statusText: 'External authentication' });
    expect(auth.refreshAccessToken).not.toHaveBeenCalled();
    expect(auth.logout).not.toHaveBeenCalled();
  });

  it('does not log out a newer account when an earlier refresh fails', () => {
    const error = jasmine.createSpy('error');
    http.get(environment.apiBaseUrl + '/protected').subscribe({ error });
    controller.expectOne(environment.apiBaseUrl + '/protected').flush({}, { status: 401, statusText: 'Expired' });
    auth.getRawToken.and.returnValue('new-account-token');
    refresh.error(new Error('Earlier session ended'));
    expect(error).toHaveBeenCalled();
    expect(auth.logout).not.toHaveBeenCalled();
  });

  it('finishes shared refresh after the initiating route cancels its request', () => {
    const first = http.get(environment.apiBaseUrl + '/cancelled-protected').subscribe();
    controller.expectOne(environment.apiBaseUrl + '/cancelled-protected').flush({}, { status: 401, statusText: 'Expired' });
    first.unsubscribe();
    const next = jasmine.createSpy('next');
    http.get(environment.apiBaseUrl + '/waiting-protected').subscribe(next);
    controller.expectOne(environment.apiBaseUrl + '/waiting-protected').flush({}, { status: 401, statusText: 'Expired' });
    expect(auth.refreshAccessToken).toHaveBeenCalledTimes(1);
    auth.getRawToken.and.returnValue(response.accessToken); refresh.next(response); refresh.complete();
    controller.expectNone(environment.apiBaseUrl + '/cancelled-protected');
    const retry = controller.expectOne(environment.apiBaseUrl + '/waiting-protected');
    expect(retry.request.headers.get('Authorization')).toBe('Bearer ' + response.accessToken);
    retry.flush({ ok: true }); expect(next).toHaveBeenCalledWith({ ok: true });
  });

  it('does not replay an earlier account request after a delayed unauthorized response', () => {
    const error = jasmine.createSpy('error');
    http.post(environment.apiBaseUrl + '/old-account-mutation', {}).subscribe({ error });
    const request = controller.expectOne(environment.apiBaseUrl + '/old-account-mutation');
    auth.getSessionVersion.and.returnValue(1); auth.getRawToken.and.returnValue('new-account-access');
    request.flush({}, { status: 401, statusText: 'Old account expired' });
    expect(error).toHaveBeenCalled(); expect(auth.refreshAccessToken).not.toHaveBeenCalled();
    controller.expectNone(environment.apiBaseUrl + '/old-account-mutation');
  });

  it('reuses an already refreshed token for a late response without rotating refresh tokens again', () => {
    http.get(environment.apiBaseUrl + '/first-protected').subscribe();
    http.get(environment.apiBaseUrl + '/late-protected').subscribe();
    const first = controller.expectOne(environment.apiBaseUrl + '/first-protected');
    const late = controller.expectOne(environment.apiBaseUrl + '/late-protected');
    first.flush({}, { status: 401, statusText: 'Expired' });
    auth.getRawToken.and.returnValue(response.accessToken); refresh.next(response); refresh.complete();
    controller.expectOne(environment.apiBaseUrl + '/first-protected').flush({ ok: true });
    late.flush({}, { status: 401, statusText: 'Expired' });
    const retry = controller.expectOne(environment.apiBaseUrl + '/late-protected');
    expect(retry.request.headers.get('Authorization')).toBe('Bearer ' + response.accessToken);
    retry.flush({ ok: true }); expect(auth.refreshAccessToken).toHaveBeenCalledTimes(1);
  });
});
