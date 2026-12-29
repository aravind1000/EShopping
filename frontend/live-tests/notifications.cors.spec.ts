import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../src/app/core/auth/auth.service';
import { NotificationService } from '../src/app/core/services/notification.service';
import { ToastService } from '../src/app/core/services/toast.service';

interface LoginResponse {
  accessToken: string;
  userId: number;
  role: string;
}

interface InboxResponse {
  content: { recipientUserId: number }[];
  totalElements: number;
}

describe('Live notification browser CORS', () => {
  const gateway = 'http://localhost:8080';
  const notificationUrl = gateway + '/api/v1/notifications';
  let token = '';
  let currentUser: { id: number } | null = null;

  beforeEach(() => {
    token = '';
    currentUser = null;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([(request, next) => next(request.clone({
          setHeaders: { Authorization: 'Bearer ' + token },
          withCredentials: true
        }))])),
        { provide: AuthService, useValue: { currentUser: () => currentUser } },
        { provide: ToastService, useValue: { error: (message: string) => fail(message) } }
      ]
    });
  });

  const roles = [
    { username: 'admin', role: 'ADMIN' },
    { username: 'john_doe', role: 'CUSTOMER' },
    { username: 'merchant_bob', role: 'MERCHANT' },
    { username: 'delivery_dan', role: 'DELIVERY_AGENT' }
  ];

  for (const account of roles) {
    it('loads real notifications and unread count for ' + account.role, async () => {
      expect(window.location.origin).withContext('Run this opt-in suite on the portal origin, with Angular serve stopped.').toBe('http://localhost:4200');

      const loginResponse = await fetch(gateway + '/api/v1/auth/login', {
        method: 'POST',
        credentials: 'omit',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ usernameOrEmail: account.username, password: 'Password@123' })
      });
      expect(loginResponse.status).toBe(200);
      const login = await loginResponse.json() as LoginResponse;
      expect(login.role).toBe(account.role);
      expect(login.accessToken).toBeTruthy();
      token = login.accessToken;
      currentUser = { id: login.userId };

      // Native fetch must pass the browser's actual preflight and response checks.
      const headers = { Authorization: 'Bearer ' + token };
      const [inboxResponse, unreadResponse] = await Promise.all([
        fetch(notificationUrl + '/my-notifications?page=0&size=15&sort=createdAt,desc&kind=ALL', {
          credentials: 'include', headers
        }),
        fetch(notificationUrl + '/unread-count', { credentials: 'include', headers })
      ]);
      expect(inboxResponse.status).toBe(200);
      expect(unreadResponse.status).toBe(200);
      const inbox = await inboxResponse.json() as InboxResponse;
      const unread = await unreadResponse.json() as { count: number };
      expect(Array.isArray(inbox.content)).toBeTrue();
      expect(inbox.content.every(notification => notification.recipientUserId === login.userId)).toBeTrue();
      expect(typeof unread.count).toBe('number');
      expect(unread.count).toBeGreaterThanOrEqual(0);

      // Also exercise the real shared Angular service used by all four portals.
      const service = TestBed.inject(NotificationService);
      const page = await firstValueFrom(service.getMyNotifications(0, 15, 'ALL'));
      expect(page.totalElements).toBe(inbox.totalElements);
      expect(page.content.every(notification => notification.userId === login.userId)).toBeTrue();
      expect(service.notifications().length).toBe(page.content.length);
      expect(typeof service.unreadCount()).toBe('number');
      expect(service.unreadCount()).toBeGreaterThanOrEqual(0);
    }, 30000);
  }
});
