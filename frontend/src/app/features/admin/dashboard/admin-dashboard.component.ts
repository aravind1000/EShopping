import { Component, OnInit, computed, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { OrderService } from '../../../core/services/order.service';
import { ProductService } from '../../../core/services/product.service';
import { DeliveryService } from '../../../core/services/delivery.service';
import { NotificationService } from '../../../core/services/notification.service';
import { WalletService } from '../../../core/services/wallet.service';
import { AuthService } from '../../../core/auth/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { PlatformCommissionSummaryDto, WalletDto } from '../../../core/models/wallet.models';
import { UserDto } from '../../../core/models/auth.models';

@Component({
  selector: 'app-admin-dashboard',
  standalone: true,
  imports: [CommonModule, RouterModule],
  template: `
    <div class="admin-dash-page">
      <div class="dash-hero">
        <div>
          <h2>System Operations Telemetry</h2>
          <p>Live catalog, partner, order, delivery and wallet information</p>
        </div>
      </div>

      <p *ngIf="loadErrors().length" role="alert">{{ loadErrors().join(' ') }} <button class="btn btn-secondary" (click)="refresh()">Retry</button></p>
      <!-- Financial Platform Overview Banner -->
      <div class="card finance-banner-card">
        <div class="finance-header">
          <div>
            <h3><i class="bi bi-bank2 me-2"></i> Platform Financial Treasury & Escrow</h3>
            <p>Live financial telemetry across customer wallet payments and merchant settlements</p>
          </div>
          <span class="badge badge-success">Platform Commission: {{ commissions() ? commissions()!.configuredCommissionPercentage + '%' : 'Unavailable' }}</span>
        </div>

        <div class="finance-metrics-row">
          <div class="finance-metric-box">
            <span class="f-title">Available Platform Balance</span>
            <strong class="f-amount text-success">{{ adminWallet()?.availableBalance != null ? (adminWallet()!.availableBalance | currency:'INR':'symbol':'1.2-2') : 'Unavailable' }}</strong>
            <small class="f-hint">Excludes customer payments held in escrow</small>
          </div>

          <div class="finance-metric-box">
            <span class="f-title">Customer Funds in Escrow</span>
            <strong class="f-amount text-info">{{ escrowBalance() != null ? (escrowBalance() | currency:'INR':'symbol':'1.2-2') : 'Unavailable' }}</strong>
            <small class="f-hint">Held until delivery or cancellation refund</small>
          </div>

          <div class="finance-metric-box">
            <span class="f-title">Earned Platform Commission</span>
            <strong class="f-amount text-primary">{{ commissions() ? (commissions()!.settledPlatformCommission | currency:'INR':'symbol':'1.2-2') : 'Unavailable' }}</strong>
            <small class="f-hint">Commission from delivered orders</small>
          </div>

          <div class="finance-metric-box">
            <span class="f-title">Gross Merchandise Value (GMV)</span>
            <strong class="f-amount text-dark">{{ commissions() ? (commissions()!.totalGrossMerchandiseValue | currency:'INR':'symbol':'1.2-2') : 'Unavailable' }}</strong>
            <small class="f-hint">Total volume processed</small>
          </div>

          <div class="finance-metric-box">
            <span class="f-title">Settlement Records</span>
            <strong class="f-amount text-info">{{ commissions()?.totalSettlementsCount ?? 'Unavailable' }}</strong>
            <small class="f-hint">{{ commissions()?.completedSettlementsCount ?? 'Unavailable' }} Completed</small>
          </div>
        </div>
      </div>

      <!-- Metrics Grid -->
      <div class="stats-grid">
        <div class="card stat-card">
          <span class="stat-icon"><i class="bi bi-box-seam"></i></span>
          <div class="stat-content">
            <span class="stat-label">Total Platform Orders</span>
            <strong class="stat-value">{{ totalOrders() ?? 'Unavailable' }}</strong>
          </div>
        </div>

        <div class="card stat-card">
          <span class="stat-icon"><i class="bi bi-tags"></i></span>
          <div class="stat-content">
            <span class="stat-label">Catalog Products</span>
            <strong class="stat-value">{{ totalProducts() ?? 'Unavailable' }}</strong>
          </div>
        </div>

        <div class="card stat-card">
          <span class="stat-icon"><i class="bi bi-truck"></i></span>
          <div class="stat-content">
            <span class="stat-label">Total Delivery Records</span>
            <strong class="stat-value">{{ totalDeliveries() ?? 'Unavailable' }}</strong>
          </div>
        </div>

        <div class="card stat-card">
          <span class="stat-icon"><i class="bi bi-bell"></i></span>
          <div class="stat-content">
            <span class="stat-label">Recorded Alerts</span>
            <strong class="stat-value">{{ totalNotifications() ?? 'Unavailable' }}</strong>
          </div>
        </div>
      </div>

      <!-- Pending Partner Approvals Card (Merchants & Delivery Partners) -->
      <div class="card pending-partners-card">
        <div class="card-header d-flex justify-content-between align-items-center">
          <div>
            <h3><i class="bi bi-shield-check me-2 text-warning"></i> Pending Partner Approvals</h3>
            <p class="mb-0 text-muted">Review new merchant registrations and courier applications requiring administrator authorization.</p>
          </div>
          <span class="badge" [ngClass]="pendingPartners().length > 0 ? 'badge-warning' : 'badge-success'">
            {{ pendingPartners().length }} {{ pendingPartners().length === 1 ? 'Pending Action' : 'Pending Actions' }}
          </span>
        </div>

        <div class="card-body p-0">
          <div *ngIf="pendingPartners().length > 0; else noPendingPartners" class="table-responsive">
            <table class="table mb-0 align-middle">
              <thead class="table-light">
                <tr>
                  <th>Partner</th>
                  <th>Role</th>
                  <th>Assigned Domain</th>
                  <th>Registered</th>
                  <th>Status</th>
                  <th class="text-end">Admin Action</th>
                </tr>
              </thead>
              <tbody>
                <tr *ngFor="let p of pendingPartners()">
                  <td>
                    <strong>{{ p.username }}</strong>
                    <small class="d-block text-muted">{{ p.email }}</small>
                  </td>
                  <td>
                    <span class="badge" [ngClass]="p.role === 'MERCHANT' ? 'badge-primary' : 'badge-info'">
                      {{ p.role === 'MERCHANT' ? '🏪 Merchant' : '🚚 Courier' }}
                    </span>
                  </td>
                  <td>
                    <span *ngIf="p.assignedCategoryName" class="badge badge-light border">
                      <i class="bi bi-tag-fill me-1 text-primary"></i> {{ p.assignedCategoryName }}
                    </span>
                    <span *ngIf="!p.assignedCategoryName" class="text-muted">—</span>
                  </td>
                  <td>
                    <small class="text-muted">{{ p.createdAt | date:'mediumDate' }}</small>
                  </td>
                  <td>
                    <span class="badge badge-warning">
                      ⏳ Pending Approval
                    </span>
                  </td>
                  <td class="text-end">
                    <button class="btn btn-success btn-sm me-2" (click)="approvePartner(p)" [disabled]="busyIds().has(p.id)" title="Approve and activate this account">
                      <i class="bi bi-check-circle-fill me-1"></i> Approve
                    </button>
                    <button class="btn btn-outline-danger btn-sm" (click)="rejectPartner(p)" [disabled]="busyIds().has(p.id)" title="Reject application">
                      <i class="bi bi-x-circle me-1"></i> Reject
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <ng-template #noPendingPartners>
            <div class="p-4 text-center text-muted">
              <i class="bi bi-check-circle text-success fs-2 d-block mb-2"></i>
              <strong>No pending partner applications</strong>
              <p class="small mb-0">All registered merchants and delivery couriers have been reviewed and approved.</p>
            </div>
          </ng-template>
        </div>
      </div>

      <!-- Quick Action Panels Grid -->
      <div class="quick-panels-grid">
        <!-- Delivery Dispatch Panel -->
        <div class="card panel-card">
          <div class="card-header">
            <h3><i class="bi bi-truck me-2"></i> Courier Task Dispatch</h3>
            <a routerLink="/admin/delivery-assignment" class="btn btn-secondary btn-sm">Open Console →</a>
          </div>
          <div class="card-body">
            <p>Assign pending ready-for-delivery orders to available couriers with custom dispatch notes.</p>
          </div>
        </div>

        <!-- Catalog Moderation Panel -->
        <div class="card panel-card">
          <div class="card-header">
            <h3><i class="bi bi-check-circle me-2"></i> Product Moderation</h3>
            <a routerLink="/admin/products" class="btn btn-secondary btn-sm">Manage Catalog →</a>
          </div>
          <div class="card-body">
            <p>Inspect merchant submissions, toggle active/inactive status, or remove prohibited listings.</p>
          </div>
        </div>

        <!-- User Accounts Panel -->
        <div class="card panel-card">
          <div class="card-header">
            <h3><i class="bi bi-people me-2"></i> User Directory</h3>
            <a routerLink="/admin/users" class="btn btn-secondary btn-sm">Manage Users →</a>
          </div>
          <div class="card-body">
            <p>Manage Customer, Merchant, Admin, and Delivery Agent role authorizations and account states.</p>
          </div>
        </div>

        <!-- Category Management Panel -->
        <div class="card panel-card">
          <div class="card-header">
            <h3><i class="bi bi-grid-3x3-gap me-2"></i> Department Categories</h3>
            <a routerLink="/admin/categories" class="btn btn-secondary btn-sm">Categories →</a>
          </div>
          <div class="card-body">
            <p>Create new departmental categories for catalog browsing and merchant categorization.</p>
          </div>
        </div>
      </div>
    </div>
  `,
  styles: [`
    .admin-dash-page { display: flex; flex-direction: column; gap: 2rem; }
    .dash-hero h2 { font-size: 1.85rem; font-weight: 800; }
    .dash-hero p { color: var(--text-secondary); }

    .finance-banner-card {
      background: linear-gradient(135deg, #0f172a 0%, #1e293b 100%);
      color: #ffffff;
      padding: 1.75rem;
      border-radius: 12px;
      box-shadow: 0 10px 25px -5px rgba(0,0,0,0.2);
    }
    .finance-header {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 1.5rem;
      border-bottom: 1px solid rgba(255,255,255,0.1);
      padding-bottom: 1rem;
    }
    .finance-header h3 { margin: 0 0 0.25rem 0; color: #ffffff; font-size: 1.25rem; font-weight: 700; }
    .finance-header p { margin: 0; color: #94a3b8; font-size: 0.875rem; }
    .finance-metrics-row {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
      gap: 1.25rem;
    }
    .finance-metric-box {
      background: rgba(255,255,255,0.06);
      border: 1px solid rgba(255,255,255,0.1);
      border-radius: 8px;
      padding: 1.25rem;
      display: flex;
      flex-direction: column;
      gap: 0.35rem;
    }
    .f-title { font-size: 0.75rem; font-weight: 700; color: #94a3b8; text-transform: uppercase; letter-spacing: 0.5px; }
    .f-amount { font-size: 1.5rem; font-weight: 800; }
    .f-hint { font-size: 0.75rem; color: #64748b; }
    .text-success { color: #10b981 !important; }
    .text-primary { color: #38bdf8 !important; }
    .text-dark { color: #f8fafc !important; }
    .text-info { color: #a855f7 !important; }
    .badge-success { background: #059669; color: #fff; padding: 0.35rem 0.75rem; border-radius: 9999px; font-size: 0.75rem; font-weight: 600; }

    .stats-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
      gap: 1.25rem;
    }
    .stat-card {
      padding: 1.5rem;
      display: flex;
      align-items: center;
      gap: 1.25rem;
      background: #ffffff;
    }
    .stat-icon { font-size: 2.2rem; }
    .stat-content { display: flex; flex-direction: column; }
    .stat-label { font-size: 0.8125rem; color: var(--text-muted); font-weight: 700; text-transform: uppercase; }
    .stat-value { font-size: 1.75rem; font-weight: 800; color: var(--text-primary); }

    .quick-panels-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
      gap: 1.5rem;
    }
    .panel-card { background: #ffffff; }
    .panel-card p { font-size: 0.9rem; color: var(--text-secondary); margin: 0; line-height: 1.5; }
  `]
})
export class AdminDashboardComponent implements OnInit {
  loadErrors = signal<string[]>([]);
  busyIds = signal(new Set<number>());
  totalOrders = signal<number | null>(null);
  totalProducts = signal<number | null>(null);
  totalDeliveries = signal<number | null>(null);
  totalNotifications = signal<number | null>(null);
  adminWallet = signal<WalletDto | null>(null);
  escrowBalance = computed(() => {
    const wallet = this.adminWallet();
    if (!wallet || wallet.availableBalance == null) return null;
    return wallet.balance - wallet.availableBalance;
  });
  commissions = signal<PlatformCommissionSummaryDto | null>(null);
  pendingPartners = signal<UserDto[]>([]);

  constructor(
    private orderService: OrderService,
    private productService: ProductService,
    private deliveryService: DeliveryService,
    private notificationService: NotificationService,
    private walletService: WalletService,
    private authService: AuthService,
    private toast: ToastService
  ) {}

  ngOnInit(): void { this.refresh(); }
  refresh(): void {
    this.loadErrors.set([]);
    this.adminWallet.set(null); this.commissions.set(null);
    this.totalOrders.set(null); this.totalProducts.set(null); this.totalDeliveries.set(null); this.totalNotifications.set(null);
    this.walletService.getWallet().subscribe({
      next: (wallet) => this.adminWallet.set(wallet),
      error: () => this.loadErrors.update(errors => [...errors, 'Wallet balance unavailable.'])
    });

    this.walletService.getAdminCommissions().subscribe({
      next: (summary) => this.commissions.set(summary),
      error: () => this.loadErrors.update(errors => [...errors, 'Commission summary unavailable.'])
    });

    this.orderService.getAllOrders(undefined, 0, 1).subscribe({
      next: (res) => this.totalOrders.set(res.totalElements),
      error: () => this.loadErrors.update(errors => [...errors, 'Order count unavailable.'])
    });

    this.productService.getAdminProducts(0, 1).subscribe({
      next: (res) => this.totalProducts.set(res.totalElements),
      error: () => this.loadErrors.update(errors => [...errors, 'Catalog count unavailable.'])
    });

    this.deliveryService.getAllDeliveries(undefined, 0, 1).subscribe({
      next: (res) => this.totalDeliveries.set(res.totalElements),
      error: () => this.loadErrors.update(errors => [...errors, 'Delivery count unavailable.'])
    });

    this.notificationService.getAllNotifications(undefined, 0, 1).subscribe({
      next: (res) => this.totalNotifications.set(res.totalElements),
      error: () => this.loadErrors.update(errors => [...errors, 'Notification count unavailable.'])
    });

    this.loadPendingPartners();
  }

  loadPendingPartners(): void {
    this.authService.getUsers().subscribe({
      next: (users) => {
        const pending = users.filter(u =>
          (u.role === 'MERCHANT' || u.role === 'DELIVERY_AGENT') &&
          (u.accountStatus === 'PENDING_APPROVAL' || u.accountStatus === 'PENDING_VERIFICATION')
        );
        this.pendingPartners.set(pending);
      },
      error: () => this.loadErrors.update(errors => [...errors, 'Partner applications unavailable.'])
    });
  }

  approvePartner(user: UserDto): void {
    if (this.busyIds().has(user.id)) return;
    this.setBusy(user.id, true);
    this.authService.updateUserStatus(user.id, 'ACTIVE', true).subscribe({
      next: () => {
        this.setBusy(user.id, false);
        this.toast.success(`Partner "${user.username}" approved and activated! They can now log in.`);
        this.loadPendingPartners();
      },
      error: (err) => {
        this.setBusy(user.id, false);
        this.toast.error('Failed to approve partner: ' + (err?.message || 'Server error'));
      }
    });
  }

  rejectPartner(user: UserDto): void {
    if (this.busyIds().has(user.id)) return;
    this.setBusy(user.id, true);
    this.authService.updateUserStatus(user.id, 'DEACTIVATED', false).subscribe({
      next: () => {
        this.setBusy(user.id, false);
        this.toast.info(`Partner application for "${user.username}" rejected.`);
        this.loadPendingPartners();
      },
      error: (err) => {
        this.setBusy(user.id, false);
        this.toast.error('Failed to reject partner: ' + (err?.message || 'Server error'));
      }
    });
  }
  private setBusy(id: number, busy: boolean): void { this.busyIds.update(ids => { const next = new Set(ids); busy ? next.add(id) : next.delete(id); return next; }); }
}
