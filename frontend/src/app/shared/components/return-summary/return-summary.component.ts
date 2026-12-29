import { Component, Input } from '@angular/core';
import { CommonModule } from '@angular/common';
import { OrderReturnDto } from '../../../core/models/order.models';
import { StatusBadgeComponent } from '../status-badge/status-badge.component';

@Component({
  selector: 'app-return-summary', standalone: true, imports: [CommonModule, StatusBadgeComponent],
  template: `
    <section class="return-summary" *ngIf="request">
      <div class="return-heading"><strong>Return #{{ request.id }}</strong><app-status-badge [status]="request.status" [label]="statusLabel(request.status)"></app-status-badge></div>
      <p><strong>Reason:</strong> {{ request.reason }}</p>
      <p *ngIf="request.customerRemarks"><strong>Customer details:</strong> {{ request.customerRemarks }}</p>
      <p *ngIf="request.remarks"><strong>Review notes:</strong> {{ request.remarks }}</p>
      <ol aria-label="Return progress">
        <li>Requested {{ request.requestedAt | date:'medium' }}</li>
        <li *ngIf="request.reviewedAt">{{ request.status === 'REJECTED' ? 'Rejected' : 'Approved' }} {{ request.reviewedAt | date:'medium' }}</li>
        <li *ngIf="request.pickedUpAt">Picked up {{ request.pickedUpAt | date:'medium' }}</li>
        <li *ngIf="request.returnedAt">Received at merchant {{ request.returnedAt | date:'medium' }}</li>
        <li *ngIf="request.completedAt">Completed {{ request.completedAt | date:'medium' }}</li>
      </ol>
      <p *ngIf="request.status === 'REQUESTED'">Your request is awaiting review.</p>
      <p *ngIf="request.status === 'APPROVED'">Approved. A courier will arrange pickup at your delivery address.</p>
      <p *ngIf="request.status === 'RETURNED_TO_MERCHANT'">The merchant has received your return. Refund processing is pending.</p>
      <p *ngIf="request.refundStatus">Refund: <strong>{{ request.refundStatus.replaceAll('_', ' ') }}</strong><span *ngIf="request.refundAmount != null"> · {{ request.refundAmount | currency:'INR' }}</span></p>
      <p *ngIf="request.status === 'COMPLETED'">The return is complete. The refund is credited to the customer's wallet.</p>
    </section>
  `,
  styles: [`.return-summary{background:var(--bg-secondary,#f8fafc);border:1px solid var(--border-subtle,#e2e8f0);border-radius:10px;padding:1rem;overflow-wrap:anywhere}.return-heading{display:flex;align-items:center;justify-content:space-between;gap:.75rem;flex-wrap:wrap}.return-summary p{margin:.5rem 0;color:var(--text-secondary,#475569)}ol{margin:.75rem 0;padding-left:1.25rem;font-size:.85rem;color:var(--text-secondary,#475569)}li{margin:.35rem 0}`]
})
export class ReturnSummaryComponent {
  @Input({ required: true }) request!: OrderReturnDto;
  statusLabel(status: string): string {
    return ({ REQUESTED: 'Awaiting review', APPROVED: 'Pickup pending', REJECTED: 'Rejected', PICKED_UP: 'Picked up', IN_TRANSIT: 'Returning to merchant', RETURNED_TO_MERCHANT: 'Received by merchant', COMPLETED: 'Return completed' } as Record<string, string>)[status] || status;
  }
}
