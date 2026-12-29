import { HttpInterceptorFn, HttpRequest, HttpHandlerFn, HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { AuthService } from '../auth/auth.service';
import { ToastService } from '../services/toast.service';
import { catchError, switchMap, throwError, defer, finalize, Observable, shareReplay, take } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthResponse } from '../models/auth.models';

let pendingRefresh: { auth: AuthService; session: number; request: Observable<AuthResponse> } | null = null;

function sharedRefresh(auth: AuthService, session: number, token: string): Observable<AuthResponse> {
  if (pendingRefresh?.auth === auth && pendingRefresh.session === session) return pendingRefresh.request;
  const refresh = { auth, session, request: undefined as unknown as Observable<AuthResponse> };
  refresh.request = defer(() => auth.refreshAccessToken()).pipe(
    take(1),
    catchError(error => {
      if (auth.getSessionVersion() === session && auth.getRawToken() === token) auth.logout(true);
      return throwError(() => error);
    }),
    finalize(() => { if (pendingRefresh === refresh) pendingRefresh = null; }),
    // A route may cancel its request while refresh is pending. Other requests still
    // need that refresh to finish, so it is independent of the first subscriber.
    shareReplay({ bufferSize: 1, refCount: false })
  );
  pendingRefresh = refresh;
  return refresh.request;
}

export const authInterceptor: HttpInterceptorFn = (req: HttpRequest<unknown>, next: HttpHandlerFn) => {
  const authService = inject(AuthService);
  const toastService = inject(ToastService);

  // Credentials are sent only to the configured application API.
  const api = new URL(environment.apiBaseUrl, window.location.origin);
  const destination = new URL(req.url, window.location.origin);
  const sameOrigin = destination.origin === api.origin;
  const apiPath = api.pathname.replace(/\/$/, '');
  if (!sameOrigin || (apiPath && destination.pathname !== apiPath && !destination.pathname.startsWith(apiPath + '/'))) {
    return next(req);
  }
  const publicAuth = /\/api\/v1\/auth\/(login|register|refresh|forgot-password|reset-password|social-login)\/?$/.test(destination.pathname);

  let authReq = req;
  const token = authService.getRawToken();
  const session = authService.getSessionVersion();

  if (token && !publicAuth) {
    authReq = req.clone({
      setHeaders: {
        Authorization: `Bearer ${token}`
      }
    });
  }

  return next(authReq).pipe(
    catchError((error: HttpErrorResponse) => {
      // Don't attempt refresh for auth endpoints (login, register, refresh)
      if (error.status === 401 && token && !publicAuth && !destination.pathname.endsWith('/auth/logout')) {
        if (authService.getSessionVersion() !== session) return throwError(() => new Error('The account session changed.'));
        const currentToken = authService.getRawToken();
        if (currentToken && currentToken !== token) {
          return next(req.clone({ setHeaders: { Authorization: `Bearer ${currentToken}` } }));
        }
        return sharedRefresh(authService, session, token).pipe(switchMap(authRes => {
          const refreshedToken = authService.getRawToken();
          if (authService.getSessionVersion() !== session || (refreshedToken !== token && refreshedToken !== authRes.accessToken)) {
            return throwError(() => new Error('The account session changed while refreshing.'));
          }
          return next(req.clone({ setHeaders: { Authorization: `Bearer ${authRes.accessToken}` } }));
        }));
      }

      // Exclude requests configured to skip toasts or endpoints with automatic graceful fallback
      const hasSkipHeader = req.headers.has('X-Skip-Toast') || req.headers.has('x-skip-toast');
      const isFallbackHandledService = (
        req.url.includes('/api/v1/cart') ||
        req.url.includes('/api/v1/delivery') ||
        req.url.includes('/api/v1/orders') ||
        req.url.includes('/api/v1/wallet') ||
        req.url.includes('/api/v1/notifications') ||
        req.url.includes('/api/v1/reviews') ||
        req.url.includes('/api/v1/inventory') ||
        req.url.includes('/api/v1/recommendations') ||
        req.url.includes('/api/v1/profile') ||
        req.url.includes(':8090')
      );

      if (hasSkipHeader || isFallbackHandledService) {
        return throwError(() => error);
      }

      // Format user-friendly error messages from backend ErrorResponse
      const isSimulatedToken = token && (token.includes('.simulated') || token.startsWith('jwt_access_token_') || token.startsWith('social_jwt_token_'));

      if (error.status === 403) {
        if (isSimulatedToken) {
          return throwError(() => error);
        }
        if (req.method !== 'GET') {
          toastService.error('You do not have permission to perform this action.');
        }
      } else if (error.status === 400 || error.status === 409 || error.status >= 500) {
        const errorMsg = error.error?.message || error.error?.error || (error.status === 0 ? 'Cannot connect to backend server. Please check your network connection.' : error.message);
        if (error.error?.fieldErrors && Array.isArray(error.error.fieldErrors)) {
          const detail = error.error.fieldErrors.map((fe: any) => `${fe.field}: ${fe.message}`).join(', ');
          toastService.error(detail || errorMsg);
        } else if (!isSimulatedToken && req.method !== 'GET') {
          toastService.error(errorMsg);
        }
      }

      return throwError(() => error);
    })
  );
};
