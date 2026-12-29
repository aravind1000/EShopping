import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule, RouterOutlet } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { LogoComponent } from '../../shared/components/logo/logo.component';
import { NotificationService } from '../../core/services/notification.service';
import { timer } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

@Component({
  selector: 'app-delivery-layout',
  standalone: true,
  imports: [CommonModule, RouterModule, RouterOutlet, LogoComponent],
  template: `
    <div class="delivery-root">
      <header class="delivery-header">
        <div class="container delivery-header-content">
          <div class="header-left">
            <app-logo [height]="36" textColor="#FFFFFF"></app-logo>
            <span class="agent-tag"><i class="bi bi-truck me-1"></i> Courier Partner</span>
          </div>
          <div class="header-right">
            <a routerLink="/delivery/notifications" class="notification-link" [attr.aria-label]="'Notifications, ' + notificationService.unreadCount() + ' unread'">
              <i class="bi bi-bell"></i><span *ngIf="notificationService.unreadCount()>0" class="unread-badge">{{notificationService.unreadCount()}}</span>
            </a>
            <span class="agent-name"><i class="bi bi-person-badge me-1"></i> {{ authService.currentUser()?.username }}</span>
            <button class="btn btn-secondary btn-sm" (click)="authService.logout()">Logout</button>
          </div>
        </div>
      </header>

      <nav class="delivery-nav">
        <div class="container nav-tabs">
          <a routerLink="/delivery/dashboard" routerLinkActive="active" [routerLinkActiveOptions]="{exact: true}" class="tab-item">
            <i class="bi bi-speedometer2 me-1"></i> Overview
          </a>
          <a routerLink="/delivery/available" routerLinkActive="active" class="tab-item">
            <i class="bi bi-inbox me-1"></i> Available Pickup Pool
          </a>
          <a routerLink="/delivery/my-deliveries" routerLinkActive="active" class="tab-item">
            <i class="bi bi-send-check me-1"></i> My Assigned Deliveries
          </a>
          <a routerLink="/delivery/notifications" routerLinkActive="active" class="tab-item">
            <i class="bi bi-bell me-1"></i> Notifications
          </a>
          <a routerLink="/delivery/returns" routerLinkActive="active" class="tab-item">
            <i class="bi bi-arrow-return-left me-1"></i> Return pickups
          </a>
          <a routerLink="/delivery/profile" routerLinkActive="active" class="tab-item">
            <i class="bi bi-person me-1"></i> Profile
          </a>
        </div>
      </nav>

      <main class="container delivery-main">
        <div *ngIf="notificationError()" role="status" class="notification-error">Notifications could not refresh. <a routerLink="/delivery/notifications">Open inbox to retry</a>.</div>
        <router-outlet></router-outlet>
      </main>
    </div>
  `,
  styles: [`
    .delivery-root {
      min-height: 100vh;
      background: #f8fafc;
      display: flex;
      flex-direction: column;
    }
    .delivery-header {
      background: #0284c7;
      color: #ffffff;
      padding: 0.75rem 0;
    }
    .delivery-header-content {
      display: flex;
      align-items: center;
      justify-content: space-between;
    }
    .header-left { display: flex; align-items: center; gap: 1rem; }
    .agent-tag {
      background: rgba(255, 255, 255, 0.2);
      padding: 0.2rem 0.6rem;
      border-radius: var(--radius-full);
      font-size: 0.75rem;
      font-weight: 700;
      text-transform: uppercase;
    }
    .header-right { display: flex; align-items: center; gap: 1rem; }
    .notification-link{color:#fff;position:relative;padding:.4rem;text-decoration:none;font-size:1.25rem}
    .unread-badge{font-size:.65rem;font-weight:800;background:#dc2626;color:#fff;border-radius:20px;padding:.1rem .3rem;position:absolute;top:0;right:-.3rem}
    .notification-error{padding:.7rem 1rem;background:#fffbeb;color:#92400e;border-radius:8px;margin-bottom:1rem}
    .agent-name { font-weight: 700; font-size: 0.9rem; }

    .delivery-nav {
      background: #ffffff;
      border-bottom: 1px solid var(--border-subtle);
    }
    .nav-tabs {
      display: flex;
      gap: 1rem;
      overflow-x:auto;
    }
    .tab-item {
      padding: 0.85rem 1rem;
      font-weight: 700;
      font-size: 0.9rem;
      color: var(--text-secondary);
      border-bottom: 3px solid transparent;
      text-decoration: none;
      white-space:nowrap;
    }
    .tab-item.active {
      color: #0284c7;
      border-bottom-color: #0284c7;
    }
    .delivery-main {
      padding: 2rem 1.25rem;
      flex: 1;
    }
    @media(max-width:640px){.agent-tag{display:none}.header-left{min-width:0}.agent-name{display:none}.header-right{gap:.5rem}.tab-item{padding:.8rem .5rem;font-size:.8rem}.delivery-main{padding:1.25rem .75rem}}
  `]
})
export class DeliveryLayoutComponent implements OnInit {
  notificationError=signal(false);
  private destroyRef=inject(DestroyRef);
  constructor(public authService: AuthService,public notificationService:NotificationService) {}
  ngOnInit():void {
    timer(0,30000).pipe(takeUntilDestroyed(this.destroyRef)).subscribe(()=>{
      this.notificationService.refreshUnreadCount().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({next:()=>this.notificationError.set(false),error:()=>this.notificationError.set(true)});
    });
  }
}
