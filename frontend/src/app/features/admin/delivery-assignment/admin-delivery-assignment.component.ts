import { Component, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { DeliveryService } from '../../../core/services/delivery.service';
import { OrderService } from '../../../core/services/order.service';
import { AuthService } from '../../../core/auth/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { DeliveryDto, DeliveryStatus } from '../../../core/models/delivery.models';
import { OrderDto, OrderItemDto } from '../../../core/models/order.models';
import { UserDto } from '../../../core/models/auth.models';
import { StatusBadgeComponent } from '../../../shared/components/status-badge/status-badge.component';
import { PaginationComponent } from '../../../shared/components/pagination/pagination.component';

@Component({
  selector: 'app-admin-delivery-assignment',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, StatusBadgeComponent, PaginationComponent],
  template: `
    <div class="admin-delivery-page">
      <div class="page-top">
        <div>
          <h2>Courier Partner Dispatch Console</h2>
          <p>Assign pending shipment orders to verified delivery couriers registered in the platform</p>
        </div>
      </div>

      <p *ngIf="isLoading()">Loading deliveries...</p><p *ngIf="loadError()" role="alert">{{ loadError() }} <button (click)="loadDeliveries(currentPage()); loadAgents()">Retry</button></p>
      <div class="card table-card">
        <div class="table-responsive">
          <table class="table" *ngIf="deliveries().length > 0; else noDeliv">
            <thead>
              <tr>
                <th>Order ID & Product Name</th>
                <th>Tracking Code</th>
                <th>Recipient & Phone</th>
                <th>Destination Address</th>
                <th>Current Status</th>
                <th>Assigned Courier</th>
                <th>Dispatch Action</th>
              </tr>
            </thead>
            <tbody>
              <tr *ngFor="let del of deliveries()">
                <!-- Order ID & Product Name (Matching Customer Order Page) -->
                <td>
                  <div class="order-product-cell">
                    <div class="order-meta-row">
                      <strong class="order-id-badge">#{{ del.orderId }}</strong>
                      <code class="order-num-tag" *ngIf="getOrderNumber(del)">{{ getOrderNumber(del) }}</code>
                    </div>

                    <!-- Products Preview (Matches customer's order page style) -->
                    <div class="product-preview-container" *ngIf="getOrderItems(del).length > 0; else fallbackProd">
                      <div class="product-item-row" *ngFor="let item of getOrderItems(del)">
                        <img
                          [src]="item.productImageUrl || 'https://images.unsplash.com/photo-1523275335684-37898b6baf30?w=100'"
                          [alt]="item.productName"
                          class="product-thumb-sm"
                        />
                        <div class="product-details-wrap">
                          <span class="product-name-txt" [title]="item.productName">{{ item.productName }}</span>
                          <span class="product-qty-badge" *ngIf="item.quantity > 1">Qty: {{ item.quantity }}</span>
                        </div>
                      </div>
                    </div>

                    <ng-template #fallbackProd>
                      <div class="product-item-fallback">
                        <i class="bi bi-box-seam me-1 text-primary"></i>
                        <span class="product-name-txt">{{ getFallbackProductName(del) }}</span>
                      </div>
                    </ng-template>
                  </div>
                </td>
                <td><code class="trk-code">{{ del.trackingNumber }}</code></td>
                <td>
                  <strong>{{ del.recipientName }}</strong>
                  <small class="d-block text-muted">{{ del.recipientPhone }}</small>
                </td>
                <td><span class="addr-text">{{ del.deliveryAddress }}</span></td>
                <td>
                  <app-status-badge [status]="del.status" [label]="del.status === 'CREATED' ? 'Merchant Packing' : (del.status === 'AVAILABLE' ? 'Ready for Pickup' : del.status)"></app-status-badge>
                </td>
                <td>
                  <span *ngIf="getAgentDisplayName(del)" class="agent-badge">
                    <i class="bi bi-bicycle me-1"></i> {{ getAgentDisplayName(del) }}
                  </span>
                  <span *ngIf="!getAgentDisplayName(del)" class="unassigned-badge">
                    <span class="text-warning"><i class="bi bi-exclamation-circle me-1"></i> Unassigned</span>
                  </span>
                </td>
                <td>
                  <button
                    class="btn btn-primary btn-sm"
                    (click)="openAssignModal(del)"
                    [disabled]="!canAssign(del)"
                  >
                    {{ del.deliveryAgentId ? 'Reassign Agent' : 'Assign Agent' }}
                  </button>
                </td>
              </tr>
            </tbody>
          </table>

          <ng-template #noDeliv>
            <p style="text-align: center; padding: 3rem; color: var(--text-muted);">No delivery records found.</p>
          </ng-template>
        </div>

        <div style="padding: 1rem; display: flex; justify-content: center;">
          <app-pagination
            [currentPage]="currentPage()"
            [totalPages]="totalPages()"
            (pageChange)="loadDeliveries($event)"
          ></app-pagination>
        </div>
      </div>

      <!-- Assign Delivery Agent Modal -->
      <div class="modal-overlay" *ngIf="selectedDelivery" (click)="closeAssignModal()">
        <div class="modal-box animate-fade-in" (click)="$event.stopPropagation()">
          <div class="modal-header">
            <div>
              <h3>Assign Courier to Order #{{ selectedDelivery.orderId }}</h3>
              <p class="modal-subtitle" *ngIf="selectedDelivery && getProductsSummary(selectedDelivery)">
                <i class="bi bi-box-seam me-1 text-primary"></i> {{ getProductsSummary(selectedDelivery) }}
              </p>
            </div>
          </div>
          <div class="modal-body">
            <p class="deliv-summary">
              <strong>Recipient:</strong> {{ selectedDelivery.recipientName }} ({{ selectedDelivery.recipientPhone }})<br>
              <strong>Address:</strong> {{ selectedDelivery.deliveryAddress }}
            </p>

            <div class="form-group">
              <label class="form-label">Select Verified Courier Partner (from Database)</label>
              <select [(ngModel)]="selectedAgentId" class="form-select">
                <option [ngValue]="null">Select a Delivery Agent</option>
                <option *ngFor="let agent of availableAgents()" [ngValue]="agent.id">
                  {{ agent.username }} ({{ agent.email }}) — {{ getActiveDeliveriesCount(agent.id) }} active deliveries on this page
                </option>
              </select>
              <small class="form-hint" *ngIf="availableAgents().length === 0" style="color: var(--warning-text); display: block; margin-top: 0.35rem;">
                No delivery agents found in system. Register a user with role "Delivery Agent" to add couriers.
              </small>
            </div>

            <div class="form-group">
              <label class="form-label">Dispatch Notes (Optional)</label>
              <input
                type="text"
                [(ngModel)]="dispatchNotes"
                maxlength="2000"
                placeholder="e.g. Ring doorbell / Call customer upon arrival"
                class="form-control"
              />
            </div>
          </div>
          <div class="modal-footer">
            <button class="btn btn-secondary" (click)="closeAssignModal()" [disabled]="isAssigning">Cancel</button>
            <button class="btn btn-accent" (click)="assignAgent()" [disabled]="!selectedAgentId || isAssigning">
              {{ isAssigning ? 'Assigning...' : 'Confirm Assignment' }}
            </button>
          </div>
        </div>
      </div>
    </div>
  `,
  styles: [`
    .admin-delivery-page { display: flex; flex-direction: column; gap: 1.5rem; }
    .page-top h2 { font-size: 1.85rem; font-weight: 800; }
    .table-card { background: #ffffff; }
    .trk-code { font-family: var(--font-mono); color: var(--primary-700); font-weight: 700; }
    .addr-text { font-size: 0.85rem; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
    .agent-badge { font-size: 0.85rem; font-weight: 700; color: var(--info-text); background: var(--info-bg); padding: 0.2rem 0.5rem; border-radius: 4px; }
    .unassigned-badge { font-size: 0.8rem; color: var(--warning-text); background: var(--warning-bg); padding: 0.2rem 0.5rem; border-radius: 4px; font-weight: 700; }

    /* Order ID & Product Cell Styles */
    .order-product-cell {
      display: flex;
      flex-direction: column;
      gap: 0.45rem;
      min-width: 180px;
      max-width: 260px;
    }
    .order-meta-row {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      flex-wrap: wrap;
    }
    .order-id-badge {
      font-weight: 800;
      font-size: 0.95rem;
      color: #0f172a;
    }
    .order-num-tag {
      font-family: var(--font-mono);
      font-size: 0.75rem;
      background: #f1f5f9;
      color: #3b82f6;
      font-weight: 700;
      padding: 0.15rem 0.4rem;
      border-radius: 4px;
      border: 1px solid #e2e8f0;
    }
    .product-preview-container {
      display: flex;
      flex-direction: column;
      gap: 0.35rem;
    }
    .product-item-row {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      background: #f8fafc;
      padding: 0.25rem 0.45rem;
      border-radius: 6px;
      border: 1px solid #e2e8f0;
    }
    .product-thumb-sm {
      width: 32px;
      height: 32px;
      object-fit: cover;
      border-radius: 4px;
      border: 1px solid #cbd5e1;
      background: #ffffff;
      flex-shrink: 0;
    }
    .product-details-wrap {
      display: flex;
      flex-direction: column;
      min-width: 0;
    }
    .product-name-txt {
      font-size: 0.8125rem;
      font-weight: 600;
      color: #1e293b;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
      max-width: 175px;
    }
    .product-qty-badge {
      font-size: 0.7rem;
      color: #64748b;
      font-weight: 600;
    }
    .product-item-fallback {
      font-size: 0.8125rem;
      font-weight: 600;
      color: #334155;
      background: #f8fafc;
      padding: 0.35rem 0.55rem;
      border-radius: 6px;
      border: 1px solid #e2e8f0;
      display: flex;
      align-items: center;
    }
    .modal-subtitle {
      font-size: 0.85rem;
      color: #475569;
      margin-top: 0.25rem;
    }

    .modal-overlay {
      position: fixed;
      inset: 0;
      background: rgba(15, 23, 42, 0.6);
      backdrop-filter: blur(4px);
      display: flex;
      align-items: center;
      justify-content: center;
      z-index: 9999;
      padding: 1rem;
    }
    .modal-box {
      background: #ffffff;
      border-radius: var(--radius-xl);
      max-width: 500px;
      width: 100%;
      box-shadow: var(--shadow-xl);
      overflow: hidden;
    }
    .modal-header { padding: 1.5rem 1.5rem 1rem; }
    .modal-body { padding: 0 1.5rem 1.5rem; }
    .deliv-summary { font-size: 0.875rem; background: var(--bg-subtle); padding: 0.75rem; border-radius: var(--radius-md); margin-bottom: 1rem; line-height: 1.5; }
    .modal-footer {
      padding: 1rem 1.5rem;
      background: var(--bg-subtle);
      display: flex;
      justify-content: flex-end;
      gap: 0.5rem;
    }
  `]
})
export class AdminDeliveryAssignmentComponent implements OnInit {
  isLoading = signal(false);
  loadError = signal('');
  deliveries = signal<DeliveryDto[]>([]);
  availableAgents = signal<UserDto[]>([]);
  ordersMap = signal<Map<number, OrderDto>>(new Map());
  currentPage = signal<number>(0);
  totalPages = signal<number>(1);

  selectedDelivery: DeliveryDto | null = null;
  selectedAgentId: number | null = null;
  dispatchNotes: string = '';
  isAssigning: boolean = false;

  constructor(
    private deliveryService: DeliveryService,
    private orderService: OrderService,
    private authService: AuthService,
    private toast: ToastService
  ) {}

  ngOnInit(): void {
    this.loadAgents();
    this.loadDeliveries(0);
  }

  getAgentDisplayName(del: DeliveryDto): string | null {
    if (!del) return null;
    const directName = del.deliveryAgentUsername || del.deliveryAgentName;
    if (directName && directName !== 'Unassigned' && !directName.startsWith('Agent #')) {
      return directName;
    }
    if (del.deliveryAgentId) {
      const matched = this.availableAgents().find(a => Number(a.id) === Number(del.deliveryAgentId));
      if (matched && matched.username) {
        return matched.username;
      }
      return directName || `Agent #${del.deliveryAgentId}`;
    }
    return null;
  }

  getOrderItems(del: DeliveryDto): OrderItemDto[] {
    if (!del || !del.orderId) return [];
    const ord = this.ordersMap().get(Number(del.orderId));
    if (ord && ord.items && ord.items.length > 0) {
      return ord.items;
    }
    return [];
  }

  getOrderNumber(del: DeliveryDto): string {
    if (!del || !del.orderId) return '';
    const ord = this.ordersMap().get(Number(del.orderId));
    return ord?.orderNumber || '';
  }

  getFallbackProductName(del: DeliveryDto): string {
    if (!del) return 'Product Item';
    if (del.customerNotes) {
      const parts = del.customerNotes.split(' - ');
      if (parts.length > 1) {
        return parts.slice(1).join(' - ');
      }
      if (!del.customerNotes.startsWith('Order #')) {
        return del.customerNotes;
      }
    }
    return 'Product Item';
  }

  getProductsSummary(del: DeliveryDto): string {
    const items = this.getOrderItems(del);
    if (items.length > 0) {
      return items.map(i => `${i.productName} (x${i.quantity})`).join(', ');
    }
    return this.getFallbackProductName(del);
  }

  loadAgents(): void {
    this.authService.getDeliveryAgents().subscribe({
      next: (agents) => {
        this.availableAgents.set(agents.filter(agent => agent.enabled && agent.accountStatus === 'ACTIVE'));
        this.enrichDeliveriesWithAgentNames(agents);
      },
      error: () => this.loadError.set('Courier accounts could not be loaded.')
    });
  }

  private enrichDeliveriesWithAgentNames(agents?: UserDto[]): void {
    const list = agents || this.availableAgents();
    this.deliveries.update(cur => cur.map(d => {
      let agentName = d.deliveryAgentUsername || d.deliveryAgentName;
      if (d.deliveryAgentId && (!agentName || agentName.startsWith('Agent #'))) {
        const matched = list.find(a => Number(a.id) === Number(d.deliveryAgentId));
        if (matched && matched.username) {
          agentName = matched.username;
        }
      }
      return {
        ...d,
        deliveryAgentUsername: agentName || (d.deliveryAgentId ? `Agent #${d.deliveryAgentId}` : undefined),
        deliveryAgentName: agentName || d.deliveryAgentName
      };
    }));
  }

  getActiveDeliveriesCount(agentId: number): number {
    return this.deliveries().filter(
      d => d.deliveryAgentId === agentId && !['DELIVERED', 'FAILED', 'RETURNED', 'CANCELLED', 'RETURNED_TO_MERCHANT', 'RETURN_REJECTED'].includes(d.status)
    ).length;
  }

  loadDeliveries(page: number): void {
    this.isLoading.set(true); this.loadError.set('');
    this.deliveryService.getAllDeliveries(undefined, page, 10).subscribe({
      next: (res) => {
        this.isLoading.set(false);
        const agents = this.availableAgents();
        const content = (res.content || []).map(d => {
          let agentName = d.deliveryAgentUsername || d.deliveryAgentName;
          if (d.deliveryAgentId && (!agentName || agentName.startsWith('Agent #')) && agents.length > 0) {
            const matched = agents.find(a => Number(a.id) === Number(d.deliveryAgentId));
            if (matched && matched.username) {
              agentName = matched.username;
            }
          }
          return {
            ...d,
            deliveryAgentUsername: agentName || (d.deliveryAgentId ? `Agent #${d.deliveryAgentId}` : undefined),
            deliveryAgentName: agentName || d.deliveryAgentName
          };
        });
        this.deliveries.set(content);
        this.currentPage.set(res.number);
        this.totalPages.set(res.totalPages);

        // Fetch any missing orders in the page to ensure product names are displayed
        content.forEach(d => {
          if (d.orderId && !this.ordersMap().has(Number(d.orderId))) {
            this.orderService.getOrderById(d.orderId).subscribe({
              next: (ord) => {
                if (ord && ord.id) {
                  const map = new Map<number, OrderDto>(this.ordersMap());
                  map.set(Number(ord.id), ord);
                  this.ordersMap.set(map);
                }
              },
              error: () => this.loadError.set('Some order details could not be loaded. Refresh to retry.')
            });
          }
        });
      },
      error: () => { this.isLoading.set(false); this.loadError.set('Deliveries could not be loaded.'); }
    });
  }

  openAssignModal(del: DeliveryDto): void {
    if (!this.canAssign(del) || this.isAssigning) return;
    this.selectedDelivery = del;
    const currentAgents = this.availableAgents();
    this.selectedAgentId = del.deliveryAgentId || (currentAgents.length > 0 ? currentAgents[0].id : null);
    this.dispatchNotes = del.notes || '';
  }

  assignAgent(): void {
    if (!this.selectedDelivery || !this.selectedAgentId || this.isAssigning || !this.canAssign(this.selectedDelivery)) return;

    this.isAssigning = true;
    const agent = this.availableAgents().find(a => Number(a.id) === Number(this.selectedAgentId));
    if (!agent) { this.isAssigning = false; this.toast.error('Select an active courier account.'); return; }
    const agentName = agent.username;
    const notes = this.dispatchNotes;

    this.deliveryService.assignDelivery(this.selectedDelivery.id, this.selectedAgentId, agentName, notes).subscribe({
      next: (updated) => {
        this.isAssigning = false;
        this.toast.success(`Delivery assigned to courier agent ${agentName}.`);
        this.deliveries.update(list => list.map(d => d.id === updated.id ? updated : d));
        this.selectedDelivery = null;
      },
      error: () => {
        this.toast.error('Unable to assign the courier. Refresh this delivery and retry.');
        this.isAssigning = false;
      }
    });
  }
  canAssign(delivery: DeliveryDto): boolean { return delivery.status === 'AVAILABLE' || delivery.status === 'ASSIGNED'; }
  closeAssignModal(): void { if (!this.isAssigning) this.selectedDelivery = null; }
}
