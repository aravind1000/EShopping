import { Component, ElementRef, OnInit, ViewChild, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { finalize, of, switchMap } from 'rxjs';
import { DeliveryService } from '../../../core/services/delivery.service';
import { AuthService } from '../../../core/auth/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { ReturnPickupDto, ReturnPickupStatus } from '../../../core/models/delivery.models';
import { PaginationComponent } from '../../../shared/components/pagination/pagination.component';
import { StatusBadgeComponent } from '../../../shared/components/status-badge/status-badge.component';

@Component({
  selector: 'app-return-deliveries', standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, PaginationComponent, StatusBadgeComponent],
  styleUrl: '../delivery-portal.css',
  styles: [`dialog.return-dialog{border:1px solid var(--border-subtle);border-radius:14px;background:var(--bg-primary,#fff);color:var(--text-primary,#0f172a);width:min(95vw,520px);padding:1.5rem;max-height:90vh;overflow:auto}dialog::backdrop{background:#0f172a99}.return-dialog form{display:flex;flex-direction:column;gap:.75rem}.return-dialog h3{margin:0}.return-dialog input,.return-dialog textarea{padding:.75rem;border:1px solid var(--border-subtle,#cbd5e1);border-radius:8px;font:inherit;background:inherit;color:inherit}.return-dialog label{font-weight:600}.return-dialog textarea{resize:vertical}`],
  template: `
    <div class="delivery-page">
      <div class="page-head"><div><h2>Return pickups</h2><p>Collect approved returns and record their handover to the merchant.</p></div><div class="actions"><button class="btn btn-secondary" [disabled]="loading() || busyId() !== null" (click)="loadReturns(currentPage())">Refresh</button><a class="btn btn-secondary" routerLink="/delivery/my-deliveries">My deliveries</a></div></div>
      <div class="filter-row"><label for="return-filter">Show</label><select id="return-filter" [(ngModel)]="filter" (ngModelChange)="loadReturns(0)" [disabled]="loading() || busyId() !== null"><option value="ALL">All visible returns</option><option value="AVAILABLE">Available to claim</option><option value="MY_ASSIGNED">Assigned to me</option></select><span class="muted">{{ totalElements() }} pickups</span></div>
      <div *ngIf="loading()" class="notice" role="status">Loading return pickups...</div>
      <div *ngIf="error()" class="error-state" role="alert">{{ error() }} <button class="btn btn-secondary btn-sm" (click)="loadReturns(currentPage())">Retry</button></div>
      <div class="delivery-grid" *ngIf="!loading() && !error()">
        <article class="card delivery-card" *ngFor="let pickup of pickups()">
          <div class="card-title"><strong>Order #{{ pickup.orderId }}</strong><app-status-badge [status]="pickup.status" [label]="pickup.status.replaceAll('_',' ')"></app-status-badge></div>
          <span class="muted">Return #{{ pickup.returnRequestId }} · Merchant #{{ pickup.merchantId }}</span>
          <dl><div><dt>Return reason</dt><dd>{{ pickup.reason }}</dd></div><div><dt>Collect from {{ pickup.recipientName || 'customer' }}</dt><dd>{{ pickup.customerAddress || 'Address unavailable' }}</dd><dd *ngIf="pickup.recipientPhone"><a [href]="'tel:' + pickup.recipientPhone">{{ pickup.recipientPhone }}</a></dd></div><div><dt>Return to merchant</dt><dd>{{ pickup.merchantAddress || 'Address unavailable' }}</dd></div><div *ngIf="pickup.deliveryAgentName"><dt>Courier</dt><dd>{{ pickup.deliveryAgentName }}</dd></div><div *ngIf="pickup.remarks"><dt>Notes</dt><dd>{{ pickup.remarks }}</dd></div><div *ngIf="pickup.pickedUpAt"><dt>Picked up</dt><dd>{{ pickup.pickedUpAt | date:'medium' }}</dd></div><div *ngIf="pickup.returnedAt"><dt>Merchant receipt</dt><dd>{{ pickup.returnedAt | date:'medium' }}<span *ngIf="pickup.receivedBy"> · {{ pickup.receivedBy }}</span></dd></div></dl>
          <div class="actions">
            <button *ngIf="pickup.status === 'AVAILABLE' && auth.isDeliveryAgent()" class="btn btn-primary" [disabled]="busyId() !== null" (click)="claim(pickup)">{{ busyId() === pickup.id ? 'Claiming...' : 'Claim return pickup' }}</button>
            <button *ngIf="pickup.status === 'ASSIGNED' && canUpdate(pickup)" class="btn btn-primary" [disabled]="busyId() !== null" (click)="openAction(pickup, 'PICKED_UP')">Confirm customer pickup</button>
            <button *ngIf="pickup.status === 'ASSIGNED' && canUpdate(pickup)" class="btn btn-secondary" [disabled]="busyId() !== null" (click)="release(pickup)">Release pickup</button>
            <button *ngIf="pickup.status === 'PICKED_UP' && canUpdate(pickup)" class="btn btn-primary" [disabled]="busyId() !== null" (click)="openAction(pickup, 'IN_TRANSIT')">Start return to merchant</button>
            <button *ngIf="pickup.status === 'IN_TRANSIT' && canUpdate(pickup)" class="btn btn-primary" [disabled]="busyId() !== null" (click)="openAction(pickup, 'RETURNED_TO_MERCHANT')">Record merchant handover</button>
          </div>
          <p class="muted" *ngIf="pickup.status === 'RETURNED_TO_MERCHANT'">Receipt recorded. The administrator handles inspection and the wallet refund.</p>
        </article>
      </div>
      <div class="card empty-state" *ngIf="!loading() && !error() && !pickups().length">No return pickups match this filter.</div>
      <app-pagination *ngIf="!loading() && !error() && totalPages() > 1" [currentPage]="currentPage()" [totalPages]="totalPages()" (pageChange)="loadReturns($event)"></app-pagination>
    </div>
    <dialog #actionDialog class="return-dialog" aria-labelledby="pickup-action-title" (cancel)="onDialogCancel($event)" (close)="selectedPickup.set(null)">
      <form *ngIf="selectedPickup() as pickup" (ngSubmit)="saveAction()">
        <h3 id="pickup-action-title">{{ actionTitle() }}</h3><p>Order #{{ pickup.orderId }} · Merchant #{{ pickup.merchantId }}</p>
        <p *ngIf="actionStatus === 'PICKED_UP'">Confirm you have collected this merchant's returned items from the customer.</p>
        <p *ngIf="actionStatus === 'IN_TRANSIT'">Confirm you are transporting these items to {{ pickup.merchantAddress }}.</p>
        <ng-container *ngIf="actionStatus === 'RETURNED_TO_MERCHANT'"><p>Confirm you handed the returned items to the merchant. This records receipt for administrator review.</p><label for="return-receiver">Received by</label><input id="return-receiver" name="receivedBy" [(ngModel)]="receivedBy" required maxlength="150" [disabled]="busyId() !== null" autofocus></ng-container>
        <label for="pickup-notes">Notes (optional)</label><textarea id="pickup-notes" name="notes" [(ngModel)]="actionNotes" rows="3" maxlength="1000" [disabled]="busyId() !== null"></textarea>
        <p class="text-danger" role="alert" *ngIf="actionError()">{{ actionError() }}</p>
        <div class="actions"><button type="button" class="btn btn-secondary" [disabled]="busyId() !== null" (click)="closeAction()">Cancel</button><button type="submit" class="btn btn-primary" [disabled]="busyId() !== null || (actionStatus === 'RETURNED_TO_MERCHANT' && !receivedBy.trim())">{{ busyId() !== null ? 'Saving...' : 'Confirm' }}</button></div>
      </form>
    </dialog>
  `
})
export class ReturnDeliveriesComponent implements OnInit {
  pickups = signal<ReturnPickupDto[]>([]);
  currentPage = signal(0); totalPages = signal(0); totalElements = signal(0);
  loading = signal(false); error = signal(''); busyId = signal<number | null>(null);
  filter: 'ALL' | 'AVAILABLE' | 'MY_ASSIGNED' = 'ALL';
  selectedPickup = signal<ReturnPickupDto | null>(null); actionError = signal('');
  actionStatus: ReturnPickupStatus = 'PICKED_UP'; actionNotes = ''; receivedBy = '';
  @ViewChild('actionDialog', { static: true }) actionDialog!: ElementRef<HTMLDialogElement>;
  private loadVersion = 0;
  constructor(private delivery: DeliveryService, public auth: AuthService, private toast: ToastService) {}
  ngOnInit(): void { this.loadReturns(0); }
  loadReturns(page: number): void {
    if (this.busyId() !== null) return;
    const version = ++this.loadVersion; this.loading.set(true); this.error.set('');
    this.delivery.getReturnDeliveries(page, 10, this.filter).pipe(
      switchMap(result => !result.content.length && page > 0 ? this.delivery.getReturnDeliveries(Math.max(0, result.totalPages - 1), 10, this.filter) : of(result)),
      finalize(() => { if (version === this.loadVersion) this.loading.set(false); })
    ).subscribe({
      next: result => { if (version !== this.loadVersion) return; this.pickups.set(result.content); this.currentPage.set(result.number); this.totalPages.set(result.totalPages); this.totalElements.set(result.totalElements); },
      error: error => { if (version === this.loadVersion) this.error.set(error?.error?.message || 'Unable to load return pickups. Please retry.'); }
    });
  }
  canUpdate(pickup: ReturnPickupDto): boolean { return this.auth.isAdmin() || Number(pickup.deliveryAgentId) === Number(this.auth.currentUser()?.id); }
  claim(pickup: ReturnPickupDto): void {
    if (this.busyId() !== null || pickup.status !== 'AVAILABLE') return;
    this.busyId.set(pickup.id);
    this.delivery.claimReturnDelivery(pickup.id).subscribe({
      next: updated => { this.busyId.set(null); this.toast.success('Return pickup assigned to you.'); this.updatePickup(updated); this.loadReturns(this.currentPage()); },
      error: error => { this.busyId.set(null); this.toast.error(error?.error?.message || 'Unable to claim this return. Refresh and retry.'); }
    });
  }
  release(pickup: ReturnPickupDto): void {
    if (this.busyId() !== null || pickup.status !== 'ASSIGNED' || !this.canUpdate(pickup)) return;
    this.busyId.set(pickup.id);
    this.delivery.updateReturnPickupStatus(pickup.id, 'AVAILABLE', 'Pickup released before customer collection').subscribe({
      next: updated => { this.busyId.set(null); this.updatePickup(updated); this.toast.success('Return pickup released for another courier.'); this.loadReturns(this.currentPage()); },
      error: error => { this.busyId.set(null); this.toast.error(error?.error?.message || 'Unable to release this pickup. Refresh and retry.'); }
    });
  }
  openAction(pickup: ReturnPickupDto, status: ReturnPickupStatus): void {
    if (this.busyId() !== null || !this.canUpdate(pickup)) return;
    this.actionStatus = status; this.actionNotes = ''; this.receivedBy = ''; this.actionError.set(''); this.selectedPickup.set(pickup);
    this.actionDialog.nativeElement.showModal();
    setTimeout(() => this.actionDialog.nativeElement.querySelector<HTMLElement>('input,textarea')?.focus());
  }
  actionTitle(): string { return this.actionStatus === 'PICKED_UP' ? 'Confirm return pickup' : this.actionStatus === 'IN_TRANSIT' ? 'Start return route' : 'Confirm merchant handover'; }
  closeAction(): void { if (this.busyId() === null) this.actionDialog.nativeElement.close(); }
  onDialogCancel(event: Event): void { if (this.busyId() !== null) event.preventDefault(); }
  saveAction(): void {
    const pickup = this.selectedPickup();
    if (!pickup || this.busyId() !== null || this.actionNotes.length > 1000 || this.receivedBy.length > 150 || (this.actionStatus === 'RETURNED_TO_MERCHANT' && !this.receivedBy.trim())) return;
    this.busyId.set(pickup.id); this.actionError.set('');
    this.delivery.updateReturnPickupStatus(pickup.id, this.actionStatus, this.actionNotes.trim() || undefined, this.receivedBy.trim() || undefined).subscribe({
      next: updated => { this.busyId.set(null); this.updatePickup(updated); this.actionDialog.nativeElement.close(); this.toast.success('Return pickup updated.'); this.loadReturns(this.currentPage()); },
      error: error => { this.busyId.set(null); this.actionError.set(error?.error?.message || 'Unable to save this return pickup. Please retry.'); }
    });
  }
  private updatePickup(updated: ReturnPickupDto): void { this.pickups.update(pickups => pickups.map(value => value.id === updated.id ? updated : value)); }
}
