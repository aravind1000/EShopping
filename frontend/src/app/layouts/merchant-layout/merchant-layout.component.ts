import { Component, OnInit, OnDestroy, signal, computed } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule, RouterOutlet, Router } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { NotificationService } from '../../core/services/notification.service';
import { ToastService } from '../../core/services/toast.service';
import { NotificationDto } from '../../core/models/notification.models';
import { LogoComponent } from '../../shared/components/logo/logo.component';
import { Subject, finalize, takeUntil } from 'rxjs';

@Component({
  selector: 'app-merchant-layout',
  standalone: true,
  imports: [CommonModule, RouterModule, RouterOutlet, LogoComponent],
  template: `
    <div class="dashboard-root" [class.sidebar-collapsed]="isSidebarCollapsed()">
      <button *ngIf="isSidebarCollapsed()" class="sidebar-backdrop" (click)="toggleSidebar()" aria-label="Close navigation"></button>
      <!-- Sidebar -->
      <aside class="dashboard-sidebar">
        <div class="sidebar-header">
          <a routerLink="/" class="sidebar-brand">
            <app-logo [height]="36" textColor="#FFFFFF"></app-logo>
          </a>
          <span class="portal-tag">Merchant Hub</span>
        </div>

        <nav class="sidebar-nav" aria-label="Merchant navigation" (click)="isSidebarCollapsed.set(false)">
          <a routerLink="/merchant/dashboard" routerLinkActive="active" [routerLinkActiveOptions]="dashboardLinkMatchOptions" class="nav-item">
            <span class="nav-icon"><i class="bi bi-graph-up-arrow"></i></span>
            <span class="nav-text">Overview & Stats</span>
          </a>
          <a routerLink="/merchant/dashboard" fragment="orders" routerLinkActive="active" [routerLinkActiveOptions]="dashboardLinkMatchOptions" class="nav-item">
            <span class="nav-icon"><i class="bi bi-inbox"></i></span>
            <span class="nav-text">Orders & Dispatch</span>
          </a>
          <a routerLink="/merchant/dashboard" fragment="finance" routerLinkActive="active" [routerLinkActiveOptions]="dashboardLinkMatchOptions" class="nav-item">
            <span class="nav-icon"><i class="bi bi-wallet2"></i></span>
            <span class="nav-text">Wallet & Settlements</span>
          </a>
          <a routerLink="/merchant/products" routerLinkActive="active" [routerLinkActiveOptions]="{exact: true}" class="nav-item">
            <span class="nav-icon"><i class="bi bi-tag"></i></span>
            <span class="nav-text">My Products</span>
          </a>
          <a routerLink="/merchant/products/new" routerLinkActive="active" class="nav-item">
            <span class="nav-icon"><i class="bi bi-plus-circle"></i></span>
            <span class="nav-text">Add Product</span>
          </a>
          <a routerLink="/merchant/inventory" routerLinkActive="active" class="nav-item">
            <span class="nav-icon"><i class="bi bi-boxes"></i></span>
            <span class="nav-text">Stock & Inventory</span>
          </a>
          <a routerLink="/merchant/notifications" routerLinkActive="active" class="nav-item">
            <span class="nav-icon"><i class="bi bi-bell"></i></span>
            <span class="nav-text">Order Alerts</span>
            <span class="notif-pill-sidebar" *ngIf="unreadCount() > 0">{{ unreadCount() }}</span>
          </a>
          <a routerLink="/merchant/profile" routerLinkActive="active" class="nav-item">
            <span class="nav-icon"><i class="bi bi-person"></i></span>
            <span class="nav-text">Merchant Profile</span>
          </a>
        </nav>

        <div class="sidebar-footer">
          <div class="user-chip">
            <div class="user-avatar">{{ authService.currentUser()?.username?.charAt(0)?.toUpperCase() }}</div>
            <div class="user-details">
              <span class="u-name">{{ authService.currentUser()?.username }}</span>
              <span class="u-role">Merchant</span>
            </div>
          </div>
          <button class="btn-logout" (click)="authService.logout()">
            <i class="bi bi-box-arrow-right me-1"></i> Logout
          </button>
        </div>
      </aside>

      <!-- Main Dashboard Content Area -->
      <div class="dashboard-main">
        <header class="dashboard-topbar">
          <button class="toggle-btn" (click)="toggleSidebar()" aria-label="Toggle Sidebar" [attr.aria-expanded]="isSidebarCollapsed()">
            <i class="bi bi-list"></i>
          </button>
          <div class="topbar-title">
            <span>Merchant Control Center</span>
          </div>
          <div class="topbar-actions">
            <!-- Merchant Notifications Bell & Dropdown -->
            <div class="merchant-notif-menu-wrap">
              <button
                class="merchant-notif-bell-btn"
                (click)="toggleNotifDropdown()"
                title="Customer Order Alerts"
                [attr.aria-expanded]="isNotifDropdownOpen()"
              >
                <i class="bi bi-bell"></i>
                <span class="merchant-notif-badge" *ngIf="unreadCount() > 0">
                  {{ unreadCount() }}
                </span>
              </button>

              <!-- Notifications Dropdown -->
              <div class="merchant-notif-dropdown animate-fade-in" *ngIf="isNotifDropdownOpen()">
                <div class="m-notif-header">
                  <div>
                    <h4 class="m-0">Customer Order Alerts</h4>
                    <small class="text-muted">{{ unreadCount() }} Unread Notifications</small>
                  </div>
                  <button class="m-mark-read-btn" (click)="markAllAsRead()" *ngIf="unreadCount() > 0">
                    Mark All Read
                  </button>
                </div>

                <div class="m-notif-empty" *ngIf="notificationError()" role="alert">
                  <p>{{ notificationError() }}</p><button type="button" class="btn btn-sm btn-secondary" (click)="loadMerchantNotifications()">Retry</button>
                </div>
                <div class="m-notif-body" *ngIf="!notificationError() && merchantNotifications().length > 0; else noNotifs">
                  <div
                    class="m-notif-item"
                    *ngFor="let n of merchantNotifications().slice(0, 5)"
                    [class.unread]="!n.read"
                    (click)="openNotification(n)"
                    (keydown.enter)="openNotification(n)"
                    (keydown.space)="openNotification(n); $event.preventDefault()"
                    tabindex="0" role="button"
                  >
                    <div class="m-notif-icon">
                      <i class="bi bi-cart-check-fill text-success" *ngIf="n.type?.includes('ORDER')"></i>
                      <i class="bi bi-bell-fill text-primary" *ngIf="!n.type?.includes('ORDER')"></i>
                    </div>
                    <div class="m-notif-content">
                      <strong class="m-notif-title">{{ cleanSubject(n.subject) }}</strong>
                      <p class="m-notif-snippet">{{ cleanSnippet(n.message) }}</p>
                      <span class="m-notif-time">{{ n.createdAt | date:'short' }}</span>
                    </div>
                  </div>
                </div>

                <ng-template #noNotifs>
                  <div class="m-notif-empty" *ngIf="!notificationError()">
                    <i class="bi bi-inbox text-muted"></i>
                    <p>No notifications yet</p>
                  </div>
                </ng-template>

                <div class="m-notif-footer">
                  <a routerLink="/merchant/notifications" (click)="isNotifDropdownOpen.set(false)" class="m-view-all">
                    View All Notifications Inbox →
                  </a>
                </div>
              </div>
            </div>

            <a routerLink="/" class="btn btn-secondary btn-sm" target="_blank">
              <i class="bi bi-shop me-1"></i> View Storefront
            </a>
          </div>
        </header>

        <!-- Live Real-Time Customer Order Floating Alert Banner -->
        <div class="live-order-alert animate-bounce-in" *ngIf="liveOrderAlert()" (click)="viewLiveOrder()">
          <div class="alert-icon-box"><i class="bi bi-cart-plus-fill"></i></div>
          <div class="alert-text-box">
            <strong>🎉 New Customer Order Received!</strong>
            <p>{{ liveOrderAlert()?.customerName }} ordered: <strong>{{ liveOrderAlert()?.items }}</strong> (Order #{{ liveOrderAlert()?.orderNumber }})</p>
          </div>
          <button class="alert-dismiss-btn" (click)="dismissLiveAlert(); $event.stopPropagation()">×</button>
        </div>

        <main class="dashboard-content">
          <router-outlet></router-outlet>
        </main>
      </div>
    </div>
  `,
  styles: [`
    .dashboard-root {
      display: flex;
      min-height: 100vh;
      background: #f8fafc;
    }
    .sidebar-backdrop { display: none; }
    .dashboard-sidebar {
      width: 260px;
      background: #0f172a;
      color: #94a3b8;
      display: flex;
      flex-direction: column;
      flex-shrink: 0;
      transition: width 0.25s cubic-bezier(0.4, 0, 0.2, 1);
      position: sticky;
      top: 0;
      height: 100vh;
      z-index: 100;
      border-right: 1px solid #1e293b;
    }
    .sidebar-header {
      padding: 1.5rem 1.25rem 1rem;
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      border-bottom: 1px solid #1e293b;
    }
    .portal-tag {
      font-size: 0.7rem;
      font-weight: 800;
      color: var(--accent-400);
      text-transform: uppercase;
      letter-spacing: 0.08em;
    }

    .sidebar-nav {
      padding: 1.25rem 0.75rem;
      display: flex;
      flex-direction: column;
      gap: 0.35rem;
      flex: 1;
      overflow-y: auto;
    }
    .nav-item {
      display: flex;
      align-items: center;
      gap: 0.75rem;
      padding: 0.75rem 1rem;
      border-radius: var(--radius-md);
      color: #94a3b8;
      font-size: 0.9rem;
      font-weight: 600;
      text-decoration: none;
      transition: all var(--transition-fast);
      position: relative;
    }
    .nav-item:hover {
      background: #1e293b;
      color: #f8fafc;
    }
    .nav-item.active {
      background: linear-gradient(135deg, var(--primary-600) 0%, var(--primary-700) 100%);
      color: #ffffff;
      box-shadow: var(--shadow-sm);
    }
    .nav-icon { font-size: 1.15rem; }
    .notif-pill-sidebar {
      margin-left: auto;
      background: #ef4444;
      color: #ffffff;
      font-size: 0.725rem;
      font-weight: 800;
      padding: 0.15rem 0.5rem;
      border-radius: 9999px;
      line-height: 1.2;
    }

    .sidebar-footer {
      padding: 1rem;
      border-top: 1px solid #1e293b;
      background: #090d16;
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }
    .user-chip {
      display: flex;
      align-items: center;
      gap: 0.75rem;
    }
    .user-avatar {
      width: 34px;
      height: 34px;
      border-radius: var(--radius-full);
      background: var(--accent-500);
      color: #fff;
      font-weight: 800;
      display: flex;
      align-items: center;
      justify-content: center;
    }
    .user-details { display: flex; flex-direction: column; line-height: 1.2; }
    .u-name { color: #f8fafc; font-size: 0.85rem; font-weight: 700; }
    .u-role { color: #64748b; font-size: 0.75rem; }
    .btn-logout {
      background: none;
      border: 1px solid #334155;
      color: #ef4444;
      padding: 0.4rem;
      border-radius: var(--radius-sm);
      font-size: 0.8rem;
      font-weight: 600;
      cursor: pointer;
    }
    .btn-logout:hover { background: #1e293b; }

    .dashboard-main {
      flex: 1;
      display: flex;
      flex-direction: column;
      min-width: 0;
      position: relative;
    }
    .dashboard-topbar {
      height: 64px;
      background: #ffffff;
      border-bottom: 1px solid var(--border-subtle);
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 0 1.5rem;
      position: sticky;
      top: 0;
      z-index: 90;
    }
    .toggle-btn {
      background: none;
      border: none;
      font-size: 1.25rem;
      color: var(--text-secondary);
      cursor: pointer;
      display: none;
    }
    .topbar-title {
      font-size: 1.1rem;
      font-weight: 700;
      color: var(--text-primary);
    }
    .topbar-actions {
      display: flex;
      align-items: center;
      gap: 1rem;
    }

    /* Topbar Notifications Bell & Dropdown */
    .merchant-notif-menu-wrap {
      position: relative;
    }
    .merchant-notif-bell-btn {
      position: relative;
      background: #f8fafc;
      border: 1px solid #e2e8f0;
      border-radius: 8px;
      width: 38px;
      height: 38px;
      display: flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      color: #475569;
      font-size: 1.15rem;
      transition: all 0.2s;
    }
    .merchant-notif-bell-btn:hover {
      background: #f1f5f9;
      color: #0f172a;
      border-color: #cbd5e1;
    }
    .merchant-notif-badge {
      position: absolute;
      top: -4px;
      right: -4px;
      background: #ef4444;
      color: #ffffff;
      font-size: 0.7rem;
      font-weight: 800;
      min-width: 18px;
      height: 18px;
      border-radius: 9999px;
      display: flex;
      align-items: center;
      justify-content: center;
      border: 2px solid #ffffff;
      box-shadow: 0 1px 2px rgba(0,0,0,0.1);
    }

    .merchant-notif-dropdown {
      position: absolute;
      top: 48px;
      right: 0;
      width: 360px;
      background: #ffffff;
      border-radius: var(--radius-xl);
      box-shadow: 0 10px 25px -5px rgba(0, 0, 0, 0.15), 0 8px 10px -6px rgba(0, 0, 0, 0.1);
      border: 1px solid #e2e8f0;
      z-index: 1000;
      overflow: hidden;
    }
    .m-notif-header {
      padding: 1rem 1.25rem;
      background: #f8fafc;
      border-bottom: 1px solid #e2e8f0;
      display: flex;
      justify-content: space-between;
      align-items: center;
    }
    .m-notif-header h4 {
      font-size: 0.95rem;
      font-weight: 800;
      color: #0f172a;
      margin: 0;
    }
    .m-mark-read-btn {
      background: none;
      border: none;
      color: #4f46e5;
      font-size: 0.775rem;
      font-weight: 700;
      cursor: pointer;
      padding: 0;
    }
    .m-mark-read-btn:hover { text-decoration: underline; }
    .m-notif-body {
      max-height: 320px;
      overflow-y: auto;
    }
    .m-notif-item {
      display: flex;
      gap: 0.75rem;
      padding: 0.85rem 1.25rem;
      border-bottom: 1px solid #f1f5f9;
      cursor: pointer;
      transition: background 0.15s;
    }
    .m-notif-item:hover { background: #f8fafc; }
    .m-notif-item.unread {
      background: #f0fdf4;
      border-left: 3px solid #16a34a;
    }
    .m-notif-icon {
      font-size: 1.15rem;
      margin-top: 0.1rem;
    }
    .m-notif-content {
      flex: 1;
      min-width: 0;
    }
    .m-notif-title {
      display: block;
      font-size: 0.85rem;
      color: #0f172a;
      line-height: 1.3;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .m-notif-snippet {
      font-size: 0.775rem;
      color: #64748b;
      margin: 0.2rem 0;
      line-height: 1.4;
      display: -webkit-box;
      -webkit-line-clamp: 2;
      -webkit-box-orient: vertical;
      overflow: hidden;
    }
    .m-notif-time {
      font-size: 0.7rem;
      color: #94a3b8;
    }
    .m-notif-empty {
      padding: 2.5rem 1.5rem;
      text-align: center;
      color: #94a3b8;
    }
    .m-notif-empty i { font-size: 2rem; margin-bottom: 0.5rem; display: block; }
    .m-notif-empty p { font-size: 0.85rem; margin: 0; }
    .m-notif-footer {
      padding: 0.75rem 1.25rem;
      background: #f8fafc;
      border-top: 1px solid #e2e8f0;
      text-align: center;
    }
    .m-view-all {
      font-size: 0.825rem;
      font-weight: 700;
      color: #4f46e5;
      text-decoration: none;
    }
    .m-view-all:hover { text-decoration: underline; }

    /* Live Floating Banner for Instant Real-Time Orders */
    .live-order-alert {
      position: fixed;
      top: 76px;
      right: 24px;
      background: #0f172a;
      color: #ffffff;
      border: 1px solid #334155;
      border-radius: 12px;
      padding: 1rem 1.25rem;
      box-shadow: 0 20px 25px -5px rgba(0,0,0,0.2), 0 10px 10px -5px rgba(0,0,0,0.1);
      display: flex;
      align-items: center;
      gap: 1rem;
      z-index: 9999;
      cursor: pointer;
      max-width: 440px;
      animation: slideInRight 0.3s ease-out;
    }
    @keyframes slideInRight {
      from { transform: translateX(100%); opacity: 0; }
      to { transform: translateX(0); opacity: 1; }
    }
    .alert-icon-box {
      font-size: 1.75rem;
      color: #4ade80;
      line-height: 1;
    }
    .alert-text-box strong {
      font-size: 0.925rem;
      display: block;
      color: #4ade80;
      margin-bottom: 0.2rem;
    }
    .alert-text-box p {
      margin: 0;
      font-size: 0.825rem;
      color: #cbd5e1;
      line-height: 1.35;
    }
    .alert-dismiss-btn {
      background: none;
      border: none;
      color: #94a3b8;
      font-size: 1.4rem;
      cursor: pointer;
      line-height: 1;
      padding: 0 0.25rem;
    }
    .alert-dismiss-btn:hover { color: #ffffff; }

    .dashboard-content {
      padding: 2rem;
      flex: 1;
    }

    @media (max-width: 768px) {
      .toggle-btn { display: block; }
      .sidebar-backdrop { display: block; position: fixed; inset: 0; background: rgba(15, 23, 42, .45); border: 0; z-index: 95; }
      .dashboard-topbar { padding: 0 .75rem; gap: .5rem; }
      .topbar-title { font-size: .85rem; }
      .topbar-actions { gap: .5rem; }
      .dashboard-sidebar {
        position: fixed;
        left: -260px;
      }
      .sidebar-collapsed .dashboard-sidebar {
        left: 0;
      }
      .dashboard-content { padding: 1.25rem; }
      .merchant-notif-dropdown { position: fixed; top: 72px; right: 1rem; left: 1rem; width: auto; }
      .live-order-alert { right: 12px; left: 12px; max-width: none; }
    }
    @media (max-width: 480px) {
      .topbar-title { display: none; }
    }
  `]
})
export class MerchantLayoutComponent implements OnInit, OnDestroy {
  readonly dashboardLinkMatchOptions = { paths: 'exact', queryParams: 'ignored', matrixParams: 'ignored', fragment: 'exact' } as const;
  isSidebarCollapsed = signal<boolean>(false);
  isNotifDropdownOpen = signal<boolean>(false);
  merchantNotifications = signal<NotificationDto[]>([]);
  notificationError = signal('');
  liveOrderAlert = signal<any | null>(null);

  unreadCount = computed(() => {
    return this.notificationService.unreadCount();
  });

  private pollTimer: any;
  private storageListener: any;
  private highestNotificationId = 0;
  private notificationsLoaded = false;
  private readonly destroyed = new Subject<void>();
  private notificationsLoading = false;

  constructor(
    public authService: AuthService,
    private notificationService: NotificationService,
    private toast: ToastService,
    private router: Router
  ) {}

  ngOnInit(): void {
    this.loadMerchantNotifications();

    // 1. Poll for notifications every 6 seconds to keep alerts live on ALL merchant pages
    this.pollTimer = setInterval(() => {
      this.loadMerchantNotifications();
      this.checkForRecentOrderAlert();
    }, 6000);

    // 2. Storage event listener across tabs/windows
    this.storageListener = (e: StorageEvent) => {
      if (e.key === 'esz_last_merchant_order_alert') {
        this.checkForRecentOrderAlert();
      }
      if (e.key && e.key.startsWith('esz_notifications_')) {
        this.loadMerchantNotifications();
      }
    };
    window.addEventListener('storage', this.storageListener);
    this.checkForRecentOrderAlert();
  }

  ngOnDestroy(): void {
    this.destroyed.next();
    this.destroyed.complete();
    if (this.pollTimer) clearInterval(this.pollTimer);
    if (this.storageListener) window.removeEventListener('storage', this.storageListener);
  }

  loadMerchantNotifications(): void {
    if (!this.authService.currentUser() || this.notificationsLoading) return;
    this.notificationsLoading = true;
    this.notificationService.getMyNotifications(0,15).pipe(takeUntil(this.destroyed),
      finalize(() => this.notificationsLoading = false)).subscribe({
      next:result=>{
        this.notificationError.set('');
        this.merchantNotifications.set(result.content);
        const newest=result.content.find(n=>n.id>this.highestNotificationId && n.type==='MERCHANT_ORDER_NEW');
        if(this.notificationsLoaded && newest){
          this.liveOrderAlert.set({customerName:'Customer',items:newest.message,orderNumber:newest.subject.split('#')[1] || '',merchantId:newest.userId});
          this.toast.info(newest.subject,'New order received');
        }
        this.highestNotificationId=Math.max(this.highestNotificationId,...result.content.map(n=>n.id));this.notificationsLoaded=true;
      },error:()=>this.notificationError.set('Unable to load notifications. Please retry.')
    });
  }
  checkForRecentOrderAlert(): void { /* New alerts are read from the authenticated notification API. */ }

  toggleSidebar(): void {
    this.isSidebarCollapsed.update(v => !v);
  }

  toggleNotifDropdown(): void {
    this.isNotifDropdownOpen.update(v => !v);
    if (this.isNotifDropdownOpen()) {
      this.loadMerchantNotifications();
    }
  }

  markAllAsRead(): void {
    this.notificationService.markAllAsRead().pipe(takeUntil(this.destroyed)).subscribe({
      next:()=>{this.merchantNotifications.update(list=>list.map(n=>({...n,read:true})));this.toast.success('Notifications marked as read.');},
      error:()=>this.toast.error('Unable to update notifications. Please retry.')
    });
  }
  openNotification(n: NotificationDto): void {
    this.notificationService.markAsRead(n.id).pipe(takeUntil(this.destroyed)).subscribe({
      next:()=>this.loadMerchantNotifications(),error:()=>this.toast.error('Unable to mark the notification as read.')
    });
    this.isNotifDropdownOpen.set(false);this.router.navigate(['/merchant/notifications']);
  }

  viewLiveOrder(): void {
    this.dismissLiveAlert();
    this.router.navigate(['/merchant/dashboard'], {fragment:'orders'});
  }

  dismissLiveAlert(): void {
    this.liveOrderAlert.set(null);
  }

  cleanSubject(sub?: string): string {
    if (!sub) return 'Order Notification';
    return sub.replace(/^🛒\s*/, '');
  }

  cleanSnippet(msg?: string): string {
    if (!msg) return '';
    if (msg.includes('<div') || msg.includes('<table')) {
      return 'Customer order details and fulfillment packing instructions';
    }
    return msg;
  }
}
